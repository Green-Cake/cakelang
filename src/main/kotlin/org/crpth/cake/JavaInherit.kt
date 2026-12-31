package org.crpth.cake

import org.crpth.cake.compile.ST
import org.crpth.cake.compile.TypeExpr
import org.crpth.cake.node.INode
import org.crpth.cake.node.NodeBlock
import org.crpth.cake.node.NodeClassRef
import org.crpth.cake.node.NodeFunction
import org.crpth.cake.node.NodeImpl
import org.crpth.cake.node.NodeMatch
import org.crpth.cake.node.NodeVarDecl
import org.crpth.cake.node.evalAt
import org.crpth.cake.type.CakeType
import org.crpth.cake.type.CakeTypeObject
import org.crpth.cake.type.JavaSimpleType
import org.crpth.cake.type.WrapperTypeObject
import org.crpth.cake.type.boxed
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Java のクラスの継承と、interface の実装の規則（インタプリタと型検査器で共通）
 *
 *   let Task: [n@Int] { @Runnable { impl let run: { self | … } } }
 *   let Panel: [n@Int] <- javax.swing.JPanel[] { impl let paintComponent: { g, self | … } }
 *
 * impl let m は、名前と引数の数（self を除く）が合うメソッドを実装する。同じ数のものがいくつもあれば、
 * 引数の型を書いたものと一致するもの、なければただ1つの抽象メソッドを選ぶ。
 */
object JavaInherit {

    /** 継承できないクラスなら、その理由 */
    fun extendError(c: Class<*>): String? = when {
        c.isInterface -> "${c.simpleName} は interface なので、<- ではなく、本体の @${c.simpleName} { … } で実装してください"
        c.isPrimitive || c.isArray || c.isEnum || c.isRecord || c.isSealed || Modifier.isFinal(c.modifiers) ||
            !Modifier.isPublic(c.modifiers) || constructors(c).isEmpty() -> "${c.simpleName} は継承できないクラスです"
        else -> null
    }

    /** @ で実装できない型なら、その理由 */
    fun implementError(c: Class<*>): String? = when {
        !c.isInterface -> "${c.simpleName} は interface ではないので @ では実装できません（クラスは let T: […] <- ${c.simpleName}[…] で継承します）"
        c.isSealed || c.isAnnotation || !Modifier.isPublic(c.modifiers) -> "${c.simpleName} は実装できない interface です"
        else -> null
    }

    /** サブクラスから呼べるコンストラクタ */
    fun constructors(c: Class<*>): List<Constructor<*>> =
        c.declaredConstructors.filter { !it.isSynthetic && visible(it.modifiers) }

    private fun visible(m: Int) = Modifier.isPublic(m) || Modifier.isProtected(m)

    fun descriptor(ps: Array<Class<*>>) = ps.joinToString("", "(", ")") { it.descriptorString() }
    fun key(m: Method) = m.name + descriptor(m.parameterTypes)

    /** c のインスタンスメソッド（public と protected。親と interface のものも含む）*/
    fun methods(c: Class<*>): List<Method> {
        val all = ArrayList(c.methods.toList())
        var k: Class<*>? = c
        while (k != null) { all += k.declaredMethods.filter { Modifier.isProtected(it.modifiers) }; k = k.superclass }
        val real = all.filter { !Modifier.isStatic(it.modifiers) }
        // ジェネリクスのための bridge は、本物があれば除く
        val ms = real.filter { b -> !b.isBridge || real.none { !it.isBridge && it.name == b.name && it.parameterCount == b.parameterCount } }
        return ms.groupBy(::key).values.map { g ->
            g.reduce { a, b ->
                when {
                    a.isBridge != b.isBridge -> if (a.isBridge) b else a
                    a.declaringClass != b.declaringClass && b.declaringClass.isAssignableFrom(a.declaringClass) -> a
                    a.declaringClass != b.declaringClass && a.declaringClass.isAssignableFrom(b.declaringClass) -> b
                    Modifier.isAbstract(a.modifiers) && !Modifier.isAbstract(b.modifiers) -> b
                    else -> a
                }
            }
        }
    }

    /** impl let の引数の型注釈（self を除く。書いていない引数は null）。引数の数が分からなければ全体が null */
    private fun params(d: NodeVarDecl): List<TypeExpr?>? {
        val init = d.init
        val ann = d.typeAnn
        val written: List<TypeExpr?>? = when (init) {
            is NodeMatch -> listOf(null)
            is NodeFunction -> buildList {
                var f: NodeFunction = init
                repeat(init.arity) { i ->
                    add(f.paramType)
                    if (i < init.arity - 1) f = f.block.children.single() as NodeFunction
                }
            }
            else -> null
        }
        if (ann is TypeExpr.Fn) {
            val ps = ArrayList<TypeExpr>()
            var t: TypeExpr = ann
            while (t is TypeExpr.Fn && (written == null || ps.size < written.size)) {
                ps += t.param
                if ((t.param as? TypeExpr.Name)?.path == listOf("Self")) break
                t = t.result
            }
            return ps.dropLast(1)
        }
        return written?.dropLast(1)
    }

    private fun classOf(t: TypeExpr?): Class<*>? = when (t) {
        is TypeExpr.JClass -> try { Class.forName(t.className, false, CakeRuntime::class.java.classLoader) } catch (_: ClassNotFoundException) { null }
        is TypeExpr.Name -> if (t.isParam || t.path.size != 1) null else if (t.path[0] == "String") String::class.java else ST.ofName(t.path[0])?.clazz
        else -> null
    }

    /** d が実装するメソッド（candidates から）。1つに決まらなければ、その理由 */
    fun select(d: NodeVarDecl, owner: String, candidates: List<Method>): Pair<Method?, String?> {
        var ms = candidates.filter { it.name == d.name }.distinctBy(::key)
        if (ms.isEmpty()) return null to "$owner に ${d.name} はありません"
        val ps = params(d)
        if (ps != null) {
            ms = ms.filter { it.parameterCount == ps.size }
            if (ms.isEmpty()) return null to "$owner の ${d.name} に、引数が（self を除いて）${ps.size} 個のものはありません"
            if (ms.size > 1) {
                val cs = ps.map(::classOf)
                ms.filter { m -> cs.indices.all { cs[it] == null || cs[it]!!.boxed() == m.parameterTypes[it].boxed() } }
                    .let { if (it.isNotEmpty()) ms = it }
            }
        }
        if (ms.size > 1) ms.filter { Modifier.isAbstract(it.modifiers) }.let { if (it.size == 1) ms = it }
        if (ms.size > 1) return null to "$owner の ${d.name} はいくつもあるので、引数の型を書いてください（例: { x@Int, self | … }）"
        val m = ms.single()
        if (Modifier.isFinal(m.modifiers)) return null to "$owner の ${d.name} は final なので上書きできません"
        return m to null
    }

    /**
     * 型が JVM で実装・上書きするメソッド。
     *   overrides … (Cake のメンバーの名前, メソッド)
     *   ifaces    … この型の本体で実装した interface
     */
    class Plan(
        val overrides: List<Pair<String, Method>>, val ifaces: List<Class<*>>, val error: Pair<INode?, String>?,
        /** impl let の宣言 → 実装するメソッド */
        val methodOf: Map<NodeVarDecl, Method>,
        /** enum の本体で実装しなかったメソッド（バリアントが impl let で実装する）*/
        val missing: List<Method> = emptyList(),
    ) {
        val keys: Set<String> = overrides.map { key(it.second) }.toSet()
    }

    /** base と inherited … 親から受け継いだ Java のクラスと interface、done … 親がすでに実装したもの */
    fun plan(
        base: Class<*>?, inherited: List<Class<*>>, done: Set<String>,
        blocks: List<Pair<Class<*>, List<NodeVarDecl>>>, direct: List<NodeVarDecl>, parentName: String,
        /** enum の共通の型か（実装しないメソッドは missing に入れる）。pending … enum が残した missing */
        open: Boolean = false, pending: List<Method> = emptyList(), hasMember: (String) -> Boolean,
    ): Plan {
        val out = ArrayList<Pair<String, Method>>()
        val methodOf = java.util.IdentityHashMap<NodeVarDecl, Method>()
        fun add(d: NodeVarDecl, m: Method) { out += d.name to m; methodOf[d] = m }
        var error: Pair<INode?, String>? = null
        fun fail(n: INode?, msg: String) { if (error == null) error = n to msg }
        for ((c, ds) in blocks) {
            implementError(c)?.let { fail(null, it) }
            val ms = methods(c)
            for (d in ds) {
                if (!d.impl) { if (ms.any { it.name == d.name }) fail(d, "${d.name} は ${c.simpleName} のメソッドなので impl を付けてください"); continue }
                val (m, e) = select(d, c.simpleName, ms)
                if (m != null) add(d, m) else fail(d, e!!)
            }
        }
        val parents = listOfNotNull(base) + inherited
        val ms = if (direct.isEmpty()) emptyList() else parents.flatMap(::methods)
        for (d in direct) {
            if (!d.impl) continue
            val (m, e) = select(d, parentName, ms)
            if (m != null) add(d, m) else if (!hasMember(d.name)) fail(d, e!!)
        }
        // 抽象メソッドが残っていないか
        val written = out.map { key(it.second) }.toSet() + done
        val objects = Any::class.java.methods.map(::key).toSet()
        val fromBase = base?.let(::methods).orEmpty()
        val concrete = (fromBase + blocks.flatMap { methods(it.first) }).filter { !Modifier.isAbstract(it.modifiers) }.map(::key).toSet()
        val missing = ArrayList<Method>()
        for (c in listOfNotNull(base) + blocks.map { it.first }) {
            val left = methods(c).filter { Modifier.isAbstract(it.modifiers) && key(it) !in written && key(it) !in objects && key(it) !in concrete }
            if (open) missing += left else left.firstOrNull()?.let { fail(null, "${c.simpleName} の ${it.name} が実装されていません") }
        }
        pending.firstOrNull { key(it) !in written && key(it) !in concrete }?.let { fail(null, "${it.declaringClass.simpleName} の ${it.name} が実装されていません") }
        return Plan(out.distinctBy { key(it.second) }, blocks.map { it.first }.distinct(), error, methodOf, missing)
    }

    /** 本体に直接書いた let */
    fun directDecls(body: INode?): List<NodeVarDecl> = (body as? NodeBlock)?.children.orEmpty().filterIsInstance<NodeVarDecl>()

    fun classOfType(t: Any?): Class<*>? = when (t) {
        is JavaSimpleType -> t.clazz
        is WrapperTypeObject -> t.clazz
        else -> null
    }

    /** インタプリタの型 type の Plan（本体を書いたままのノードから求める）*/
    fun planFor(type: CakeTypeObject): Plan = type.javaPlan ?: run {
        val rt = type.runtime!!
        val body = type.source!!.body
        val blocks = (body as? NodeBlock)?.children.orEmpty().filterIsInstance<NodeImpl>().mapNotNull { n ->
            val saved = rt.scope
            rt.scope = type.namespace(rt).scope
            try {
                val c = if (n.trait is NodeClassRef) classOfType(n.trait.evalAt(rt)) else try { classOfType(n.trait.evalAt(rt)) } catch (_: RuntimeException) { null }
                c?.let { it to n.body.children.filterIsInstance<NodeVarDecl>() }
            } finally { rt.scope = saved }
        }
        val parent = type.parentType
        val up = parent?.ancestors()?.map(::planFor)?.toList().orEmpty()
        plan(type.javaBase, up.flatMap { it.ifaces }, up.flatMap { it.keys }.toSet(), blocks,
            if (type.inherits) directDecls(body) else emptyList(), parent?.label ?: type.javaParent?.simpleName ?: "",
            type.baseOf != null, up.flatMap { it.missing }) { parent?.hasMember(it) == true }
    }.also { type.javaPlan = it }

    /** 親の Java のコンストラクタを、引数から選ぶ（JavaConstructors と同じ規則）。戻り値の引数は変換済み */
    fun pickConstructor(c: Class<*>, args: List<Any>): Pair<Constructor<*>, List<Any?>> {
        val ks = constructors(c).filter { it.parameterCount == args.size }
        fun specific(a: Constructor<*>, b: Constructor<*>) = JavaArgs.moreSpecific(a.parameterTypes, b.parameterTypes)
        for (level in JavaArgs.levels) {
            ks.filter { k -> args.indices.all { JavaArgs.accepts(k.parameterTypes[it], args[it].javaClass, level) } }
                .reduceOrNull { a, b -> if (specific(b, a) && !specific(a, b)) b else a }
                ?.let { k -> return k to args.indices.map { org.crpth.cake.type.toJavaArg(args[it], k.parameterTypes[it]) } }
        }
        throw RuntimeException("${c.simpleName} に合うコンストラクタがありません（引数: ${args.joinToString(", ") { CakeRuntime.typeOf(it).label }}）")
    }
}

/** <- U[…] の [ ] の値（親のコンストラクタに渡す引数）*/
class SuperArgs(val values: List<Any>)

/** size 個の値を集めて SuperArgs にする関数 */
class SuperArgsFn(private val size: Int, private val got: List<Any> = emptyList()) : MultiArg {
    override fun applyAll(args: List<Any>): Any = (got + args).let { if (it.size >= size) SuperArgs(it) else SuperArgsFn(size, it) }
    override fun run(arg: Any): Any = applyAll(listOf(arg))
}
