package org.crpth.cake.compile

import org.crpth.cake.*
import org.crpth.cake.node.*
import org.crpth.cake.func.*
import org.crpth.cake.type.*
import org.crpth.cake.CakeRuntime.Companion.typeOf
import java.lang.classfile.ClassFile
import java.lang.classfile.CodeBuilder
import java.lang.classfile.TypeKind
import java.lang.constant.ClassDesc
import java.lang.constant.ConstantDesc
import java.lang.constant.ConstantDescs.CD_Object
import java.lang.constant.ConstantDescs.CD_String
import java.lang.constant.ConstantDescs.CD_int
import java.lang.constant.ConstantDescs.CD_void
import java.lang.constant.ConstantDescs.INIT_NAME
import java.lang.constant.MethodTypeDesc
import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.util.IdentityHashMap

// ============================================================
// レコードを本物の Java のクラスにする
//
//   let Point: [x@Int, y@Double, name@String]
//
// は、次のようなクラスになる（Java から見た形）。
//
//   public final class Point extends CakeRecord {
//       private final int x; private final double y; private final String name;
//       public Point(CakeTypeObject type, int x, double y, String name) { … }
//       public int x()  public double y()  public String name()   // Java 用のアクセサ
//       public Object cakeField(int i)                            // Cake のゲッターと分解用
//   }
//
// 継承（let T: [a@Int, b@String] <- U[a, 0]）すると、U のクラスのサブクラスになる。U のフィールドは U のクラスのものを使い、
// コンストラクタは、継承したものも含むすべてのフィールドの値（と、Java の親のコンストラクタの引数）を受け取る。
// Java のクラスを継承したときは CakeRecord の代わりにそのクラスのサブクラスになり、CakeObject を自分で実装する。
//
// フィールドの JVM の型は、型注釈の名前で決める:
//   Int → int、Double → double、Long → long（Float・Short・Byte・Char も同じ）、Bool → boolean、
//   String → String、それ以外（型引数 A! を含む）→ Object
// ジェネリクスは静的な検査だけで、実行時は消去される（A! は Object）。
//
// クラスは、型を定義したノード（のフィールドの並び）ごとに1つ。
//   インタプリタ: 最初の値を作るときに、ClassFile API で生成して読み込む
//   コンパイラ:   コンパイル時に生成して jar に入れる（実行時に ClassFile API は不要）
// ============================================================

/** 生成するレコードのクラスの親 */
abstract class CakeRecord(final override val type: CakeTypeObject) : CakeObject {
    // Eq と Hash を実装した型なら、その eq と hash を使う。同じ物は、eq にかかわらず等しい（Java の equals の決まり）
    override fun equals(other: Any?): Boolean = this === other || Operators.equal(this, other) ?:
        (other is CakeRecord && other.type === type && type.fields.indices.all { cakeField(it) == other.cakeField(it) })

    override fun hashCode(): Int = Operators.hash(this) ?:
        type.fields.indices.fold(System.identityHashCode(type)) { h, i -> 31 * h + cakeField(i).hashCode() }

    override fun toString(): String = describe()

    companion object {
        @JvmStatic
        fun outOfRange(i: Int): RuntimeException = IndexOutOfBoundsException("フィールドの番号が範囲外です: $i")
    }
}

/** maker … ふつうのレコードはコンストラクタ、継承した型は static メソッド make */
class RecordClassInfo(val clazz: Class<*>, val shape: RecordShape, val maker: MethodHandle)

/** 値を作る関数: (型, すべてのフィールドの値, Java の親のコンストラクタの記述子, その引数) */
typealias RecordMaker = (CakeTypeObject, List<Any>, String?, List<Any?>) -> Any

/**
 * レコードのクラスのフィールドの並び。
 *   fields … すべてのフィールド（自分のもの、継承したものの順）
 *   parent … 親の Cake の型の並び。javaParent … 直接継承した Java のクラス
 */
class RecordShape(val fields: List<Slot>, val parent: RecordShape?, val parentClass: ClassDesc?, val javaParent: Class<*>?) {
    /** jvm … JVM のフィールドの名前（番号を使うので、Cake の名前に何が来ても安全。サブクラスとも重ならない）*/
    class Slot(val name: String, val jvm: String, val desc: ClassDesc)

    val depth: Int = if (parent == null) 0 else parent.depth + 1
    val inherits: Boolean get() = parent != null || javaParent != null
    val javaBase: Class<*>? get() = javaParent ?: parent?.javaBase
    /** このクラスで宣言する JVM のフィールド */
    val declared: List<Slot> get() = fields.filter { s -> parent == null || s !in parent.fields }

    companion object {
        fun of(fields: List<Pair<String, INode>>, parent: RecordShape? = null, parentClass: ClassDesc? = null, javaParent: Class<*>? = null): RecordShape {
            val prefix = if (parent == null || parent.fields.isEmpty()) "f" else "f${parent.depth + 1}_"
            val own = fields.mapIndexed { i, (name, node) ->
                parent?.fields?.firstOrNull { it.name == name } ?: Slot(name, "$prefix$i", RecordClassGen.jvmType(node))
            }
            return RecordShape(own + parent?.fields.orEmpty().filter { it !in own }, parent, parentClass, javaParent)
        }
    }
}

/** レコードのクラスの登録と生成 */
object RecordClasses {
    private val cache = IdentityHashMap<Any, RecordClassInfo>()

    /** コンパイル済みのクラス（フィールドの並び → 値を作る関数。生成コードの new を呼ぶ） */
    val preset = IdentityHashMap<Any, RecordMaker>()

    private var counter = 0

    /** key は NodeRecordType.fields（同じ定義なら同じリスト） */
    private fun infoFor(type: CakeTypeObject): RecordClassInfo = synchronized(this) {
        val src = type.source!!
        // 継承した型は、親の値によってクラスが変わるので、型ごとに作る
        if (type.inherits) type.classInfo ?: define(type).also { type.classInfo = it }
        else cache.getOrPut(src.fields) { define(type) }
    }

    private fun define(type: CakeTypeObject): RecordClassInfo {
        val src = type.source!!
        val parent = type.parentType?.let(::infoFor)
        val shape = RecordShape.of(src.fields, parent?.shape, parent?.let { ClassDesc.of(it.clazz.name) }, type.javaParent)
        val plan = JavaInherit.planFor(type)
        plan.error?.let { throw RuntimeException(it.second) }
        val name = "cake.rec." + safeName(type.name ?: "Anonymous") + "\$" + (counter++)
        val cls = RecordClassGen.define(name, RecordClassGen.bytes(name, shape, seq = SeqTrait.isSeqRecord(src), javaPlan = plan, superNames = superNames(src)))
        val lookup = MethodHandles.publicLookup()
        return RecordClassInfo(cls, shape,
            if (shape.inherits) lookup.unreflect(cls.methods.single { it.name == RecordClassGen.MAKE }) else lookup.unreflectConstructor(cls.constructors.single()))
    }

    /** 値を作る。values は、継承したものも含むすべてのフィールドの値（変換済み）*/
    fun instantiate(type: CakeTypeObject, key: Any, fields: List<Pair<String, INode>>, values: List<Any>): CakeObject {
        val base = type.javaBase
        val (ctor, args) = base?.let { c ->
            val given = type.javaArgs(values)
            val known = type.ancestors().first { it.javaParent != null }.javaCtor
            if (known != null) known.first to known.second.mapIndexed { i, p ->
                toJavaArg(given[i], p) ?: throw RuntimeException("型が合いません: ${c.simpleName} の ${i + 1}番目の引数は ${p.simpleName} です")
            }
            else JavaInherit.pickConstructor(c, given).let { (k, a) -> JavaInherit.descriptor(k.parameterTypes) to a }
        } ?: (null to emptyList())
        try {
            synchronized(this) { preset[key] }?.let { return it(type, values, ctor, args) as CakeObject } // コンパイル済み: リフレクションなし
            // インタプリタだけで動かすとき: その場でクラスを作る
            val info = infoFor(type)
            return (if (info.shape.inherits) info.maker.invoke(type, values.toTypedArray<Any?>(), ctor, args.toTypedArray())
                else info.maker.invokeWithArguments(listOf<Any>(type) + values)) as CakeObject
        } catch (e: Exception) {
            if (base == null || e is CakeError || e is ReturnSignal || e is CompiledReturn) throw e
            throw RuntimeException("${base.name} のコンストラクタが例外を投げました: $e", e)
        }
    }

    /** 本体の super$m の m（入れ子の型の本体は除く）。親の Java のメソッドを呼ぶメソッドを作るのに使う */
    fun superNames(n: NodeRecordType): Set<String> {
        val out = LinkedHashSet<String>()
        fun walk(x: INode) {
            if (x is NodeRecordType) return
            if (x is NodeDollar && x.viaSuper) out += x.name
            CakeLinker.children(x).forEach(::walk)
        }
        n.body?.let(::walk)
        return out
    }

    private fun safeName(s: String): String =
        s.map { if (it.isLetterOrDigit() || it == '_') it else '$' }.joinToString("").ifEmpty { "Anonymous" }
}

/** ClassFile API でレコードのクラスを作る（インタプリタとコンパイラで共通） */
object RecordClassGen {
    private val CD_RECORD = ClassDesc.of(CakeRecord::class.java.name)
    private val CD_TYPE = ClassDesc.of(CakeTypeObject::class.java.name)

    // Java 側の名前と重なるアクセサは作らない
    private val reserved = setOf("get", "size", "getType", "equals", "hashCode", "toString", "getClass", "wait", "notify", "notifyAll")

    private object Loader : ClassLoader(CakeRecord::class.java.classLoader) {
        fun define(name: String, b: ByteArray): Class<*> = defineClass(name, b, 0, b.size)
    }

    fun define(name: String, bytes: ByteArray): Class<*> = Loader.define(name, bytes)

    /** 継承した型のクラスの、値を作る static メソッド */
    const val MAKE = "cake\$make"
    private const val TYPE_FIELD = "cake\$type"
    private val CD_OBJECT_IFACE = ClassDesc.of(CakeObject::class.java.name)
    private val CD_RT = ClassDesc.of(CakeRT::class.java.name)
    private fun desc(c: Class<*>): ClassDesc = ClassDesc.ofDescriptor(c.descriptorString())
    private fun kindOf(c: Class<*>): TypeKind = TypeKind.from(c)

    /** フィールドの型注釈から JVM の型を決める */
    fun jvmType(typeNode: INode): ClassDesc {
        val te = (typeNode as? NodeTypeExpr)?.type as? TypeExpr.Name ?: return CD_Object
        if (te.isParam || te.path.size != 1 || te.args.isNotEmpty()) return CD_Object
        return ST.descOfName(te.path[0])
    }

    private fun kind(t: ClassDesc): TypeKind = ST.ofDesc(t)?.tk ?: TypeKind.REFERENCE

    private fun box(c: CodeBuilder, t: ClassDesc) { ST.ofDesc(t)?.let { c.boxPrim(it) } }

    /** レコードのクラスが実装する、trait の JVM の interface */
    class TraitIface(val desc: ClassDesc, val methods: List<TraitMethod>)

    /**
     * trait のメンバーのメソッド cake$名前（self より前の引数 arity 個）の中身。
     *   field    … impl<T> のフィールドで実装したなら、その番号（getfield で返す）
     *   direct   … 関数で実装していて d を持つなら、それを直接呼ぶ
     *   property … let x@Int のような、値そのものを返すメンバー
     */
    class TraitMethod(val name: String, val arity: Int, val direct: DirectTarget?, val field: Int?, val property: Boolean)

    /**
     * そのメンバーの関数（impl let か既定の実装）の static メソッド d(関数, 引数…, self)。
     * params は self より前の引数の JVM の型（int / double / boolean / Object）、ret は戻り値の型
     */
    class DirectTarget(val owner: ClassDesc, val desc: MethodTypeDesc, val params: List<ClassDesc>, val ret: ClassDesc)

    fun bytes(
        className: String, shape: RecordShape, traits: List<TraitIface> = emptyList(), seq: Boolean = false,
        javaPlan: JavaInherit.Plan? = null, superNames: Set<String> = emptySet(),
        /** jar に書き出すとき: Java 向けのコンストラクタとメソッド */
        export: JavaExport.Record? = null,
    ): ByteArray {
        // 内部で使うものは、書き出すときは javac から見えないようにする
        val hidden = if (export != null) ClassFile.ACC_SYNTHETIC else 0
        val self = ClassDesc.of(className)
        val fields = shape.fields
        val types = fields.map { it.desc }
        val fieldNames = fields.map { it.jvm }
        val base = shape.javaBase
        val superDesc = shape.parentClass ?: shape.javaParent?.let(::desc) ?: CD_RECORD

        return ClassFile.of().build(self) { cb ->
            cb.withVersion(ClassFile.JAVA_17_VERSION, 0)
            cb.withFlags(ClassFile.ACC_PUBLIC or ClassFile.ACC_SUPER) // 継承できるように final にはしない
            cb.withSuperclass(superDesc)
            val ifaces = (traits.map { it.desc } + (if (seq) listOf(ClassDesc.of(CakeRecordSeq::class.java.name)) else emptyList()) + // @Seq なら ISeq になる
                (if (shape.javaParent != null) listOf(CD_OBJECT_IFACE) else emptyList()) + javaPlan?.ifaces.orEmpty().map(::desc)).distinct()
            if (ifaces.isNotEmpty()) cb.withInterfaceSymbols(ifaces)

            if (shape.javaParent != null) { // CakeRecord の代わり
                cb.withField(TYPE_FIELD, CD_TYPE, ClassFile.ACC_PRIVATE or ClassFile.ACC_FINAL)
                cb.withMethodBody("getType", MethodTypeDesc.of(CD_TYPE), ClassFile.ACC_PUBLIC) { c ->
                    c.aload(0); c.getfield(self, TYPE_FIELD, CD_TYPE); c.areturn()
                }
                // Eq と Hash を実装した型なら、その eq と hash。なければ Java の親のもの
                val bool = java.lang.constant.ConstantDescs.CD_boolean
                fun viaEq(m: java.lang.reflect.Method, helper: String, box: ClassDesc, unbox: String, type: MethodTypeDesc) {
                    if (java.lang.reflect.Modifier.isFinal(m.modifiers) || java.lang.reflect.Modifier.isAbstract(m.modifiers)) return
                    if (JavaInherit.key(m) in javaPlan?.keys.orEmpty()) return // 自分で上書きしている
                    cb.withMethodBody(m.name, type, ClassFile.ACC_PUBLIC) { c ->
                        val args = { c.aload(0); if (m.parameterCount == 1) c.aload(1) }
                        val none = c.newLabel()
                        args()
                        c.invokestatic(CD_RT, helper, MethodTypeDesc.of(CD_Object, List(m.parameterCount + 1) { CD_Object }))
                        c.dup(); c.ifnull(none)
                        c.checkcast(box); c.invokevirtual(box, unbox, MethodTypeDesc.of(type.returnType())); c.ireturn()
                        c.labelBinding(none)
                        c.pop(); args()
                        c.invokespecial(superDesc, m.name, type); c.ireturn()
                    }
                }
                viaEq(shape.javaParent.getMethod("equals", Any::class.java), "eqOrNull", java.lang.constant.ConstantDescs.CD_Boolean, "booleanValue", MethodTypeDesc.of(bool, CD_Object))
                viaEq(shape.javaParent.getMethod("hashCode"), "hashOrNull", java.lang.constant.ConstantDescs.CD_Integer, "intValue", MethodTypeDesc.of(CD_int))
            }

            // Java のメソッドの実装・上書き: Cake のメンバーに、引数と self を渡す
            for ((member, m) in javaPlan?.overrides.orEmpty()) {
                val type = MethodTypeDesc.of(desc(m.returnType), m.parameterTypes.map(::desc))
                cb.withMethodBody(m.name, type, ClassFile.ACC_PUBLIC) { c ->
                    c.aload(0)
                    c.loadConstant(member as ConstantDesc)
                    c.loadConstant(m.parameterCount as ConstantDesc)
                    c.anewarray(CD_Object)
                    var slot = 1
                    m.parameterTypes.forEachIndexed { j, p ->
                        c.dup(); c.loadConstant(j as ConstantDesc)
                        c.loadLocal(kindOf(p), slot); box(c, desc(p))
                        c.aastore()
                        slot += kindOf(p).slotSize()
                    }
                    c.invokestatic(CD_RT, "callOverride", MethodTypeDesc.of(CD_Object, CD_Object, CD_String, CD_Object.arrayType()))
                    if (m.returnType == Void.TYPE) { c.pop(); c.return_(); return@withMethodBody }
                    val k = ST.ofDesc(desc(m.returnType))
                    c.loadConstant(k?.boxDesc ?: desc(m.returnType))
                    c.loadConstant(m.name as ConstantDesc)
                    c.invokestatic(CD_RT, "overrideResult", MethodTypeDesc.of(CD_Object, CD_Object, java.lang.constant.ConstantDescs.CD_Class, CD_String))
                    if (k != null) c.unboxExact(k) else c.checkcast(desc(m.returnType))
                    c.return_(kindOf(m.returnType))
                }
            }

            // super$m: 上書きする前の、親の Java のメソッド
            if (base != null) for (m in JavaInherit.methods(base)) {
                if (m.name !in superNames || java.lang.reflect.Modifier.isAbstract(m.modifiers)) continue
                val type = MethodTypeDesc.of(desc(m.returnType), m.parameterTypes.map(::desc))
                cb.withMethodBody(superBridgeName(shape.depth, m.name), type, ClassFile.ACC_PUBLIC) { c ->
                    c.aload(0)
                    var slot = 1
                    for (p in m.parameterTypes) { c.loadLocal(kindOf(p), slot); slot += kindOf(p).slotSize() }
                    c.invokespecial(superDesc, m.name, type)
                    c.return_(kindOf(m.returnType))
                }
            }
            // trait のメソッド: 型が実装したメンバー（関数）を、引数と self を渡して呼ぶ
            for (tm in traits.flatMap { it.methods }.distinctBy { it.name }) {
                val (name, arity, direct) = Triple(tm.name, tm.arity, tm.direct)
                val desc = MethodTypeDesc.of(CD_Object, *List(arity) { CD_Object }.toTypedArray())
                cb.withMethodBody(traitMethodName(name), desc, ClassFile.ACC_PUBLIC or hidden) { c ->
                    if (tm.field != null) {
                        c.aload(0); c.getfield(self, fieldNames[tm.field], types[tm.field])
                        box(c, types[tm.field])
                        c.areturn()
                        return@withMethodBody
                    }
                    if (tm.property) {
                        c.aload(0); c.loadConstant(name as ConstantDesc)
                        c.invokestatic(ClassDesc.of(CakeRT::class.java.name), "traitProp", MethodTypeDesc.of(CD_Object, CD_Object, CD_String))
                        c.areturn()
                        return@withMethodBody
                    }
                    if (direct != null) {
                        // 型が実装した関数の d を直接呼ぶ: d(関数, 引数…, this)
                        val slow = c.newLabel()
                        val slowPop = c.newLabel()
                        direct.params.forEachIndexed { j, t -> // プリミティブで受け取る引数は、型が違えば遅い方へ
                            ST.ofDesc(t)?.let { k -> c.aload(j + 1); c.instanceOf(k.boxDesc); c.ifeq(slow) }
                        }
                        c.aload(0)
                        c.loadConstant(name as ConstantDesc)
                        c.invokestatic(ClassDesc.of(CakeRT::class.java.name), "traitFn", MethodTypeDesc.of(CD_Object, CD_Object, CD_String))
                        c.dup(); c.instanceOf(direct.owner); c.ifeq(slowPop)
                        c.checkcast(direct.owner)
                        direct.params.forEachIndexed { j, t -> c.aload(j + 1); ST.ofDesc(t)?.let { c.unboxExact(it) } }
                        c.aload(0)
                        c.invokestatic(direct.owner, "d", direct.desc)
                        if (direct.ret == CD_Object) c.invokestatic(CD_RT, "trampoline", MethodTypeDesc.of(CD_Object, CD_Object)) // d が TailCall を返したとき
                        else box(c, direct.ret)
                        c.areturn()
                        c.labelBinding(slowPop)
                        c.pop()
                        c.labelBinding(slow)
                    }
                    c.aload(0)
                    c.loadConstant(name as ConstantDesc)
                    c.loadConstant(arity as ConstantDesc)
                    c.anewarray(CD_Object)
                    for (j in 0 until arity) { c.dup(); c.loadConstant(j as ConstantDesc); c.aload(j + 1); c.aastore() }
                    c.invokestatic(ClassDesc.of(CakeRT::class.java.name), "invokeTrait",
                        MethodTypeDesc.of(CD_Object, CD_Object, CD_String, CD_Object.arrayType()))
                    c.areturn()
                }
            }
            // コンパイル済みのコードが getfield で直接読むので public
            shape.declared.forEach { cb.withField(it.jvm, it.desc, ClassFile.ACC_PUBLIC or ClassFile.ACC_FINAL or hidden) }

            // コンストラクタ (CakeTypeObject, 各フィールド, Java の親のコンストラクタの引数)。親のコンストラクタごとに作る
            val ctors: List<Array<Class<*>>> = base?.let { b -> JavaInherit.constructors(b).map { it.parameterTypes } } ?: listOf(emptyArray())
            fun ctorType(fs: List<ClassDesc>, ps: Array<Class<*>>) = MethodTypeDesc.of(CD_void, listOf(CD_TYPE) + fs + ps.map(::desc))
            for (ps in ctors) cb.withMethodBody(INIT_NAME, ctorType(types, ps), ClassFile.ACC_PUBLIC or hidden) { c ->
                val slots = HashMap<String, Int>()
                var slot = 2
                for (f in fields) { slots[f.jvm] = slot; slot += kind(f.desc).slotSize() }
                // 親のコンストラクタが、上書きしたメソッドを呼んでもよいように、フィールドを先に入れる
                if (shape.javaParent != null) { c.aload(0); c.aload(1); c.putfield(self, TYPE_FIELD, CD_TYPE) }
                for (f in shape.declared) {
                    c.aload(0)
                    c.loadLocal(kind(f.desc), slots[f.jvm]!!)
                    c.putfield(self, f.jvm, f.desc)
                }
                c.aload(0)
                if (shape.javaParent == null) c.aload(1)
                for (f in shape.parent?.fields.orEmpty()) c.loadLocal(kind(f.desc), slots[f.jvm]!!)
                for (p in ps) { c.loadLocal(kindOf(p), slot); slot += kindOf(p).slotSize() }
                c.invokespecial(superDesc, INIT_NAME,
                    if (shape.javaParent != null) MethodTypeDesc.of(CD_void, ps.map(::desc)) else ctorType(shape.parent?.fields.orEmpty().map { it.desc }, ps))
                c.return_()
            }

            // 継承した型: static Object make(型, すべてのフィールドの値, Java の親のコンストラクタの記述子, その引数)
            if (shape.inherits) cb.withMethodBody(MAKE,
                MethodTypeDesc.of(CD_Object, CD_TYPE, CD_Object.arrayType(), CD_String, CD_Object.arrayType()),
                ClassFile.ACC_PUBLIC or ClassFile.ACC_STATIC or hidden) { c ->
                for (ps in ctors) {
                    val next = c.newLabel()
                    if (base != null) {
                        c.aload(2); c.loadConstant(JavaInherit.descriptor(ps) as ConstantDesc)
                        c.invokevirtual(CD_Object, "equals", MethodTypeDesc.of(java.lang.constant.ConstantDescs.CD_boolean, CD_Object))
                        c.ifeq(next)
                    }
                    c.new_(self); c.dup(); c.aload(0)
                    fun load(array: Int, i: Int, t: ClassDesc) {
                        c.aload(array); c.loadConstant(i as ConstantDesc); c.aaload()
                        val k = ST.ofDesc(t)
                        if (k != null) c.unboxExact(k) else if (t != CD_Object) c.checkcast(t)
                    }
                    types.forEachIndexed { i, t -> load(1, i, t) }
                    ps.forEachIndexed { i, p -> load(3, i, desc(p)) }
                    c.invokespecial(self, INIT_NAME, ctorType(types, ps))
                    c.areturn()
                    c.labelBinding(next)
                }
                if (base != null) {
                    c.iconst_m1()
                    c.invokestatic(CD_RECORD, "outOfRange", MethodTypeDesc.of(ClassDesc.of(RuntimeException::class.java.name), CD_int))
                    c.athrow()
                }
            }

            // Object cakeField(int i)
            cb.withMethodBody("cakeField", MethodTypeDesc.of(CD_Object, CD_int), ClassFile.ACC_PUBLIC) { c ->
                types.forEachIndexed { i, t ->
                    val next = c.newLabel()
                    c.iload(1)
                    c.loadConstant(i as ConstantDesc)
                    c.if_icmpne(next)
                    c.aload(0)
                    c.getfield(self, fieldNames[i], t)
                    box(c, t)
                    c.areturn()
                    c.labelBinding(next)
                }
                c.iload(1)
                c.invokestatic(CD_RECORD, "outOfRange", MethodTypeDesc.of(ClassDesc.of(RuntimeException::class.java.name), CD_int))
                c.athrow()
            }

            // Java 用のアクセサ（x() など）
            val javaNames = (listOfNotNull(base) + javaPlan?.ifaces.orEmpty()).flatMap(JavaInherit::methods).filter { it.parameterCount == 0 }.map { it.name }.toSet()
            if (export != null) export.generate(cb, shape, superDesc, ifaces, javaNames)
            else for (f in shape.declared) {
                if (f.name in reserved || f.name in javaNames || !f.name.all { it.isLetterOrDigit() || it == '_' }) continue
                cb.withMethodBody(f.name, MethodTypeDesc.of(f.desc), ClassFile.ACC_PUBLIC) { c ->
                    c.aload(0)
                    c.getfield(self, f.jvm, f.desc)
                    c.return_(kind(f.desc))
                }
            }
        }
    }
}

/** trait のメンバー name の、JVM の interface でのメソッド名（CakeRecord などのメソッドと重ならないように）*/
fun traitMethodName(name: String) = "cake\$" + name

/** レコード型のノード → クラスのフィールドの並び（コンパイル時）*/
class RecordShapes(private val checker: CakeTypeChecker, private val p: ProgramAst, private val prefix: String) {
    private val cache = IdentityHashMap<NodeRecordType, RecordShape>()

    fun of(n: NodeRecordType): RecordShape = cache[n] ?: run {
        val def = checker.recordDefs[n]
        val up = def?.parent?.node
        RecordShape.of(n.fields, up?.let(::of), up?.let { ClassDesc.of(CakeLinker.recordClassName(prefix, p.index[it]!!, p)) }, def?.javaParent)
    }.also { cache[n] = it }
}
