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
//       public Object get(int i)                                  // Cake のゲッターと分解用
//   }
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
abstract class CakeRecord(type: CakeTypeObject) : CakeObject(type, emptyList()) {
    abstract fun get(i: Int): Any

    fun size(): Int = type.fields.size

    /** CakeObject.values の代わり（読み取り専用のビュー） */
    override val values: List<Any>
        get() = object : AbstractList<Any>() {
            override val size: Int get() = this@CakeRecord.size()
            override fun get(index: Int): Any = this@CakeRecord.get(index)
        }

    override fun equals(other: Any?): Boolean =
        other is CakeRecord && other.type === type && (0 until size()).all { get(it) == other.get(it) }

    override fun hashCode(): Int =
        (0 until size()).fold(System.identityHashCode(type)) { h, i -> 31 * h + get(i).hashCode() }

    override fun toString(): String =
        if (type.fields.isEmpty() && type.enumOf != null) type.name ?: "" // enum のフィールドのないバリアント
        else (type.name ?: "") + type.fields.indices.joinToString(", ", "(", ")") { "${type.fields[it].name}=${get(it)}" }

    companion object {
        @JvmStatic
        fun outOfRange(i: Int): RuntimeException = IndexOutOfBoundsException("フィールドの番号が範囲外です: $i")
    }
}

class RecordClassInfo(val clazz: Class<*>, val ctor: MethodHandle)

/** レコードのクラスの登録と生成 */
object RecordClasses {
    private val cache = IdentityHashMap<Any, RecordClassInfo>()

    /** コンパイル済みのクラス（フィールドの並び → 値を作る関数。生成コードの new を呼ぶ） */
    val preset = IdentityHashMap<Any, (CakeTypeObject, List<Any>) -> CakeRecord>()

    private var counter = 0

    /** key は NodeRecordType.fields（同じ定義なら同じリスト） */
    fun infoFor(key: Any, fields: List<Pair<String, INode>>, displayName: String, seq: Boolean): RecordClassInfo =
        synchronized(this) {
            cache.getOrPut(key) {
                val cls = RecordClassGen.define("cake.rec." + safeName(displayName) + "\$" + (counter++), fields, seq)
                RecordClassInfo(cls, MethodHandles.publicLookup().unreflectConstructor(cls.constructors.single()))
            }
        }

    fun instantiate(type: CakeTypeObject, key: Any, fields: List<Pair<String, INode>>, values: List<Any>): CakeRecord {
        synchronized(this) { preset[key] }?.let { return it(type, values) } // コンパイル済み: リフレクションなし
        // インタプリタだけで動かすとき: その場でクラスを作る
        val info = infoFor(key, fields, type.name ?: "Anonymous", SeqTrait.isSeqRecord(type.source))
        return info.ctor.invokeWithArguments(listOf<Any>(type) + values) as CakeRecord
    }

    private fun safeName(s: String): String =
        s.map { if (it.isLetterOrDigit() || it == '_') it else '$' }.joinToString("").ifEmpty { "Anonymous" }
}

/** ClassFile API でレコードのクラスを作る（インタプリタとコンパイラで共通） */
object RecordClassGen {
    private val CD_RECORD = ClassDesc.of(CakeRecord::class.java.name)
    private val CD_TYPE = ClassDesc.of(CakeTypeObject::class.java.name)

    // Java 側の名前と重なるアクセサは作らない
    private val reserved = setOf("get", "size", "getValues", "getType", "getTypeGetter", "equals", "hashCode", "toString", "getClass", "wait", "notify", "notifyAll")

    private object Loader : ClassLoader(CakeRecord::class.java.classLoader) {
        fun define(name: String, b: ByteArray): Class<*> = defineClass(name, b, 0, b.size)
    }

    fun define(name: String, fields: List<Pair<String, INode>>, seq: Boolean): Class<*> = Loader.define(name, bytes(name, fields, seq = seq))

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

    fun bytes(className: String, fields: List<Pair<String, INode>>, traits: List<TraitIface> = emptyList(), seq: Boolean = false): ByteArray {
        val self = ClassDesc.of(className)
        val types = fields.map { jvmType(it.second) }
        val fieldNames = fields.indices.map { "f$it" } // フィールド名は番号（Cake の名前に何が来ても安全）

        return ClassFile.of().build(self) { cb ->
            cb.withVersion(ClassFile.JAVA_17_VERSION, 0)
            cb.withFlags(ClassFile.ACC_PUBLIC or ClassFile.ACC_FINAL or ClassFile.ACC_SUPER)
            cb.withSuperclass(CD_RECORD)
            val ifaces = traits.map { it.desc } + (if (seq) listOf(ClassDesc.of(CakeRecordSeq::class.java.name)) else emptyList()) // @Seq なら ISeq になる
            if (ifaces.isNotEmpty()) cb.withInterfaceSymbols(ifaces)
            // trait のメソッド: 型が実装したメンバー（関数）を、引数と self を渡して呼ぶ
            for (tm in traits.flatMap { it.methods }.distinctBy { it.name }) {
                val (name, arity, direct) = Triple(tm.name, tm.arity, tm.direct)
                val desc = MethodTypeDesc.of(CD_Object, *List(arity) { CD_Object }.toTypedArray())
                cb.withMethodBody(traitMethodName(name), desc, ClassFile.ACC_PUBLIC) { c ->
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
                        box(c, direct.ret)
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
            fields.indices.forEach { cb.withField(fieldNames[it], types[it], ClassFile.ACC_PUBLIC or ClassFile.ACC_FINAL) }

            // コンストラクタ (CakeTypeObject, 各フィールド)
            cb.withMethodBody(INIT_NAME, MethodTypeDesc.of(CD_void, *(listOf(CD_TYPE) + types).toTypedArray()), ClassFile.ACC_PUBLIC) { c ->
                c.aload(0)
                c.aload(1)
                c.invokespecial(CD_RECORD, INIT_NAME, MethodTypeDesc.of(CD_void, CD_TYPE))
                var slot = 2
                types.forEachIndexed { i, t ->
                    c.aload(0)
                    c.loadLocal(kind(t), slot)
                    c.putfield(self, fieldNames[i], t)
                    slot += ST.ofDesc(t)?.width ?: 1
                }
                c.return_()
            }

            // Object get(int i)
            cb.withMethodBody("get", MethodTypeDesc.of(CD_Object, CD_int), ClassFile.ACC_PUBLIC) { c ->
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
            fields.forEachIndexed { i, (name, _) ->
                if (name in reserved || !name.all { it.isLetterOrDigit() || it == '_' }) return@forEachIndexed
                cb.withMethodBody(name, MethodTypeDesc.of(types[i]), ClassFile.ACC_PUBLIC) { c ->
                    c.aload(0)
                    c.getfield(self, fieldNames[i], types[i])
                    c.return_(kind(types[i]))
                }
            }
        }
    }
}

/** trait のメンバー name の、JVM の interface でのメソッド名（CakeRecord などのメソッドと重ならないように）*/
fun traitMethodName(name: String) = "cake\$" + name
