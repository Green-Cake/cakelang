package org.crpth.cake.type

import org.crpth.cake.CakeField
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.CakeNamespace
import org.crpth.cake.CakeObject
import org.crpth.cake.CakeRuntime
import org.crpth.cake.JavaInherit
import org.crpth.cake.PlainObject
import org.crpth.cake.Scope
import org.crpth.cake.SuperArgs
import org.crpth.cake.applyAll
import org.crpth.cake.compile.RecordClasses

open class CakeTypeObject(
    /** フィールド。この型で宣言したもの（ownCount 個。コンストラクタの引数）の後に、親から継承したものが続く */
    override val fields: List<CakeField>,
    declScope: Scope,
    /** 型を定義したノード。値はこのノードごとに生成した JVM のクラス（CakeRecord）になる */
    val source: org.crpth.cake.node.NodeRecordType? = null,
    val ownCount: Int = fields.size,
    /** <- で継承した親（Cake の型か、Java のクラスのどちらか）*/
    val parentType: CakeTypeObject? = null,
    val javaParent: Class<*>? = null,
    /** enum の共通のメンバーを持つ型なら、その enum（本体の Self は enum になる）*/
    val baseOf: CakeEnum? = null,
) : CakeType, CakeFunction {

    override val clazz: Class<*> get() = this::class.java

    override var name: String? = null

    /** 実装した trait（@Trait { … } で登録される）*/
    val traits = LinkedHashSet<CakeTrait>()

    /** 実装した trait の、self を受け取らないメンバー（let x@Int）のうち、impl let で実装したもの: x$m は値そのもの */
    val properties = HashSet<String>()

    /** trait のメンバーの値（名前 → 関数）。JVM の interface のメソッドから引く */
    val traitMembers = HashMap<String, Any>()

    /** baseOf のある型の、バリアントが実装するメンバー */
    val abstracts = LinkedHashSet<String>()

    /** @Trait の impl let の型（trait に書いたもの）。上書きするときに使う */
    val memberTypes = HashMap<String, org.crpth.cake.compile.TypeExpr>()

    /** @Runnable { … } のように、この型の本体で実装した Java の interface */
    val javaIfaces = LinkedHashSet<Class<*>>()

    /** 自分のフィールドの値から、親に渡す引数（SuperArgs）を計算する関数 */
    var superArgs: Any? = null

    /** 静的に決まった、Java の親のコンストラクタ（記述子と、引数の型）。なければ値を作るときに選ぶ */
    var javaCtor: Pair<String, List<Class<*>>>? = null

    /** インタプリタが作った JVM のクラスと、その計画 */
    var javaPlan: JavaInherit.Plan? = null
    var classInfo: org.crpth.cake.compile.RecordClassInfo? = null

    /** enum のバリアントなら、その enum と名前 */
    var enumOf: CakeEnum? = null
    var variantName: String? = null

    /** 型を作ったランタイム（本体の初期化に使う）*/
    var runtime: org.crpth.cake.CakeRuntime? = null

    // ---- 継承 ----

    val inherits: Boolean get() = parentType != null || javaParent != null

    /** 自分と、Cake の親（近い順）*/
    fun ancestors(): Sequence<CakeTypeObject> = generateSequence(this) { it.parentType }

    /** 継承した Java のクラス（親の親のものも含む）*/
    val javaBase: Class<*>? get() = ancestors().firstNotNullOfOrNull { it.javaParent }

    /** 値の JVM のクラスが持つ、Java の親と interface */
    fun javaSupers(): List<Class<*>> = listOfNotNull(javaBase) + ancestors().flatMap { it.initialize(); it.javaIfaces }

    /** public なインスタンスメソッド name を持つ、Java の親か interface */
    fun javaOwner(name: String): Class<*>? =
        javaSupers().firstOrNull { c -> c.methods.any { it.name == name && !java.lang.reflect.Modifier.isStatic(it.modifiers) } }

    fun isA(t: CakeTypeObject): Boolean = t === this || (parentType != null && ancestors().any { it === t })

    fun implements(t: CakeTrait): Boolean = ancestors().any { it.initialize(); t in it.traits }

    fun isProperty(name: String): Boolean = ancestors().any { name in it.properties } && !hasField(name)

    /** 本体（@Trait { … } を含む）がまだ実行されていなければ実行する */
    fun initialize() { runtime?.let { ns.find(it, "Self") } }

    /** 自分か親の本体を実行している途中か */
    val initializing: Boolean get() {
        var t: CakeTypeObject? = this
        while (t != null) { if (t.ns.initializing) return true; t = t.parentType }
        return false
    }

    fun hasMember(name: String): Boolean = runtime?.let { ns.find(it, name) } != null || name in abstracts

    /** メンバー name（上書きしたものを優先し、なければ親のもの）*/
    fun member(name: String): Any =
        runtime?.let { ns.find(it, name) } ?: throw RuntimeException("$label に '$name' はありません")

    /** trait のメンバー name の値。本体（@Trait { … }）がまだ実行されていなければ実行する */
    fun traitMember(name: String): Any {
        traitMembers[name]?.let { return it }
        initialize()
        traitMembers[name]?.let { return it }
        parentType?.let { p -> return ns.scope.findLocal(name)?.getValue() ?: p.traitMember(name) }
        return runtime?.let { ns.find(it, name) } ?: throw RuntimeException("$label に trait のメンバー $name がありません")
    }

    protected val ns: CakeNamespace = CakeNamespace({ name ?: "<anonymous>" }, declScope, self = baseOf ?: this).also { ns ->
        ns.parentNs = parentType?.ns
        (parentType?.let { it.baseOf ?: it } ?: javaParent?.let { CakeRuntime.wrapperOf(it) })?.let {
            ns.scope.declare("Super", org.crpth.cake.Variable(false, CakeRuntime.typeOf(it), it))
        }
        ns.validate = { names ->
            names.firstOrNull { hasField(it) }?.let {
                throw RuntimeException("$label: namespace のメンバー '$it' がフィールド名と重複しています")
            }
        }
    }

    override fun namespace(runtime: CakeRuntime) = ns

    override fun hasField(fieldName: String) = fields.any { it.name == fieldName }

    override val label: String
        get() = name ?: fields.joinToString(", ", "[", "]") { "${it.name}@${it.type.label}" }

    override fun coerce(v: Any): Any? = if (v is CakeObject && v.type.isA(this)) v else null

    // ---- 値を作る ----

    override fun run(arg: Any): Any = if (ownCount == 0) build(emptyList()) else collect(emptyList(), arg)

    private fun collect(got: List<Any>, arg: Any): Any {
        val next = got.plus(listOf(fit(got.size, arg)))
        if (next.size == ownCount) return build(next)
        return object : CakeFunction {
            override fun run(arg: Any): Any = collect(next, arg)
        }
    }

    private fun fit(i: Int, arg: Any): Any = fields[i].type.coerce(arg) ?: throw RuntimeException(
        "型が合いません: $label.${fields[i].name} は ${fields[i].type.label} です"
    )

    private fun build(own: List<Any>): Any {
        val src = source ?: return PlainObject(this, own)
        return RecordClasses.instantiate(this, src.fields, src.fields, expand(own))
    }

    /** 自分のフィールドの値から、継承したものも含めたすべてのフィールドの値を求める */
    internal fun expand(own: List<Any>): List<Any> {
        val p = parentType ?: return own
        if (p.baseOf != null) return own // enum の共通の型にはフィールドがない
        val args = parentArgs(own)
        if (args.size != p.ownCount) throw RuntimeException("${p.label} のフィールドは ${p.ownCount} 個ですが、引数が ${args.size} 個あります")
        val all = p.expand(args.indices.map { p.fit(it, args[it]) })
        return own + fields.drop(ownCount).map { f -> all[p.fields.indexOfFirst { it.name == f.name }] }
    }

    private fun parentArgs(own: List<Any>): List<Any> =
        (applyAll(superArgs ?: throw RuntimeException("$label の親の引数がまだ計算できません"), own.ifEmpty { listOf(Unit) }) as SuperArgs).values

    /** すべてのフィールドの値から、Java の親のコンストラクタに渡す引数を求める */
    fun javaArgs(all: List<Any>): List<Any> {
        if (javaParent != null) return parentArgs(all.take(ownCount))
        val p = parentType ?: return emptyList()
        return p.javaArgs(p.fields.map { f -> all[fields.indexOfFirst { it.name == f.name }] })
    }

    override fun getter(fieldName: String): CakeFunction {
        if (!hasField(fieldName)) throw RuntimeException("$label にフィールド '$fieldName' はありません")
        return object : CakeFunction {
            override fun run(arg: Any): Any {
                val o = arg as? CakeObject
                if (o == null || !o.type.isA(this@CakeTypeObject)) throw RuntimeException(
                    "$label.$fieldName には $label のオブジェクトが必要です" +
                            "（渡された値: ${arg}）"
                )
                return o.cakeField(o.type.fields.indexOfFirst { it.name == fieldName })
            }
        }
    }

    override fun toString() = label

    override fun assignableFrom(type: CakeType) = type is CakeTypeObject && type.isA(this)

}
