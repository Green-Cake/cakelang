package org.crpth.cake.node

import org.crpth.cake.CakeError
import org.crpth.cake.items
import org.crpth.cake.CakeObject
import org.crpth.cake.CakeRuntime
import org.crpth.cake.Scope
import org.crpth.cake.Variable
import org.crpth.cake.compile.HasChildren
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.type.CakeEnum
import org.crpth.cake.type.CakeTypeObject

/**
 * enum { Variant[fields] { body } …; let m: …; let a@型; @Trait { … } }。typeParams は let Maybe<T!> の T
 *   base      … 共通のメンバーを持つ、フィールドのない型。すべてのバリアントがこれを継承する（メンバーがなければ null）
 *   abstracts … 値のない let。バリアントが impl let で実装する
 */
class NodeEnum(
    val variants: List<Pair<String, NodeRecordType>>, val typeParams: List<String> = emptyList(),
    val base: NodeRecordType? = null, val abstracts: List<NodeAbstractMember> = emptyList(),
) : INode, HasChildren {

    override val children: List<INode> get() = variants.map { it.second } + listOfNotNull(base)

    /** let で付けた名前（フィールドの型から自身を参照するため）*/
    var selfName: String? = null

    fun withTypeParams(ps: List<String>) = NodeEnum(variants, ps, base, abstracts).also { it.pos = pos; it.selfName = selfName }

    /** 本体をコンパイル済みのものに差し替える */
    fun compiled(f: (NodeRecordType) -> NodeRecordType) =
        NodeEnum(variants.map { (n, v) -> n to f(v) }, typeParams, base?.let(f), abstracts).also { it.pos = pos; it.selfName = selfName }

    override fun eval(runtime: CakeRuntime): Any {
        val e = CakeEnum(runtime.scope, this)
        val saved = runtime.scope
        selfName?.let { nm ->
            // フィールドの型（tail@List<A!> など）から、この enum を名前で引けるようにする
            runtime.scope = Scope(saved).also { it.declare(nm, Variable(false, CakeRuntime.typeOf(e), e)) }
        }
        try {
            base?.let { e.setBase(it.enumBase(runtime, e, abstracts)) }
            for ((name, node) in variants) e.addVariant(name, node.variantOf(runtime, e.base))
        } finally {
            runtime.scope = saved
        }
        return e
    }
}

// ============================================================
// パターン
// ============================================================

sealed class Pattern {
    /** _ */
    data object Wild : Pattern()
    /** 名前（小文字で始まる）: 値をその名前で受け取る */
    class Bind(val name: String) : Pattern()
    /** 数・文字列・true / false */
    class Lit(val value: Any) : Pattern()
    /**
     * Maybe.Value[value] / Value[_] / Null / Person[name, _] / Person[age: a]
     *   prefix … enum を指す式（Maybe）。省略すると、値の enum のバリアントを名前で探し、なければレコード型とみなす
     *   subs   … フィールドのパターン（[...] を書かなければ null: フィールドは見ない）
     *   fields … 名前: パターン と書いたときの、フィールドの名前（順番に並べたときは null）
     *   type   … レコード型とみなすときの、型を指す式
     */
    class Variant(val prefix: INode?, val name: String, val subs: List<Pattern>?, val fields: List<String>?, val type: INode) : Pattern() {
        /** type を使うか（型検査が決める）*/
        var byType = false
    }

    /** #(a, _rest, z): rest は、残りを受け取る名前の前にある subs の数（なければ -1）*/
    class Seq(val subs: List<Pattern>, val rest: Int, val restName: String?) : Pattern()

    /** #("key": p, …): type は Dict を指す式 */
    class Dict(val type: INode, val keys: List<Any>, val subs: List<Pattern>) : Pattern()

    /**
     * [| a, b; c, d |]（要素）/ [| r x c |]（大きさ）
     *   type … Matrix を指す式
     *   subs … 要素のパターン（行ごと）か、行数と列数のパターン
     *   same … 等しくなければならない subs の番号の組（同じ名前を2回書いたもの）
     */
    class Matrix(val type: INode, val size: Boolean, val rows: Int, val cols: Int, val subs: List<Pattern>, val same: List<Pair<Int, Int>>) : Pattern()

    /** すべての値に合う（_ か名前）*/
    val irrefutable: Boolean get() = this is Wild || this is Bind

    /** パターンが受け取る名前（出てきた順）*/
    fun names(): List<String> = when (this) {
        is Bind -> listOf(name)
        is Variant -> subs.orEmpty().flatMap { it.names() }
        is Matrix -> subs.flatMap { it.names() }
        is Dict -> subs.flatMap { it.names() }
        is Seq -> if (rest < 0) subs.flatMap { it.names() } else subs.take(rest).flatMap { it.names() } + restName!! + subs.drop(rest).flatMap { it.names() }
        else -> emptyList()
    }

    override fun toString(): String = when (this) {
        Wild -> "_"
        is Bind -> name
        is Lit -> showLit(value)
        is Variant -> name + (subs?.indices?.joinToString(", ", "[", "]") { i -> (fields?.let { it[i] + ": " } ?: "") + subs[i] } ?: "")
        is Seq -> subs.map { it.toString() }.toMutableList().also { if (rest >= 0) it.add(rest, "_$restName") }.joinToString(", ", "#(", ")")
        is Dict -> keys.indices.joinToString(", ", "#(", ")") { showLit(keys[it]) + ": " + subs[it] }
        is Matrix -> {
            val shown = subs.toMutableList()
            for ((i, j) in same) shown[j] = subs[i]
            if (size) shown.joinToString(" x ", "[| ", " |]") else shown.chunked(cols).joinToString("; ", "[| ", " |]") { it.joinToString(", ") }
        }
    }
}

private fun showLit(v: Any) = if (v is String) "\"$v\"" else if (v == Unit) "unit" else v.toString()

/** v が p に合えば、受け取る名前と値を binds に入れて true */
fun matchPattern(runtime: CakeRuntime, p: Pattern, v: Any, binds: MutableMap<String, Any>): Boolean = when (p) {
    Pattern.Wild -> true
    is Pattern.Bind -> { binds[p.name] = v; true }
    is Pattern.Lit -> cakeEquals(p.value, v)
    is Pattern.Matrix -> matchMatrix(runtime, p, v, binds)
    is Pattern.Seq -> {
        val n = p.subs.size
        val got = Patterns.seqParts(v, if (p.rest < 0) n else p.rest, if (p.rest < 0) 0 else n - p.rest, p.rest >= 0)
        if (got != null && p.rest >= 0) binds[p.restName!!] = got[n]!!
        got != null && p.subs.indices.all { matchPattern(runtime, p.subs[it], got[it]!!, binds) }
    }
    is Pattern.Dict -> Patterns.isRecord(v, p.type.evalAt(runtime)) && p.subs.indices.all { i ->
        val x = Patterns.dictGet(v, p.keys[i])
        x != null && matchPattern(runtime, p.subs[i], x, binds)
    }
    is Pattern.Variant -> {
        val pre = p.prefix?.evalAt(runtime)
        val vs = Patterns.fields(v, pre, if (pre is CakeEnum) null else runtime.typeOrNull(p), p.name, p.subs?.size ?: -1, p.fields)
        vs != null && p.subs.orEmpty().indices.all { matchPattern(runtime, p.subs!![it], vs[it]!!, binds) }
    }
}

/** レコード型とみなすときの型。型の名前でなければ null（enum のバリアントを、enum の名前を省いて書いたもの）*/
private fun CakeRuntime.typeOrNull(p: Pattern.Variant): Any? =
    if (p.prefix != null) p.type.evalAt(this) else if (scope.find(p.name) == null) null else p.type.evalAt(this) as? CakeTypeObject

/** パターンが値を調べる処理（インタプリタとコンパイル版で同じもの）*/
object Patterns {

    /**
     * v が、enum（null なら v の enum）のバリアント name か、レコード型 type なら、見るフィールドの値。合わなければ null
     *   count … パターンの数（[...] がなければ -1）
     */
    @JvmStatic fun fields(v: Any, enum: Any?, type: Any?, name: String, count: Int, names: List<String>?): Array<Any?>? {
        val t = (v as? CakeObject)?.type ?: return null
        val shape = if (enum is CakeEnum || (enum == null && t.enumOf != null && t.variantName == name)) {
            if (t.enumOf == null || t.variantName != name || (enum != null && t.enumOf !== enum)) return null
            t
        } else {
            if (type != null && type !is CakeTypeObject) throw RuntimeException("$name はレコード型ではありません")
            if (type == null || !t.isA(type as CakeTypeObject)) return null
            type
        }
        if (count < 0) return emptyArray()
        if (names == null && count != shape.ownCount) throw RuntimeException("${shape.label} のフィールドは ${shape.ownCount} 個ですが、パターンは $count 個です")
        return Array(count) { i ->
            val f = names?.get(i) ?: shape.fields[i].name
            if (names != null && shape.fields.none { it.name == f }) throw RuntimeException("${shape.label} に $f というフィールドはありません")
            field(v, f)
        }
    }

    /** フィールド name の値（子の型では、並びが違うことがある）*/
    @JvmStatic fun field(v: Any, name: String): Any = (v as CakeObject).cakeField(v.type.fields.indexOfFirst { it.name == name })

    @JvmStatic fun isRecord(v: Any, type: Any): Boolean = v is CakeObject && v.type.isA(type as CakeTypeObject)

    /** 先頭の front 個、末尾の back 個、（rest なら）残り。大きさが合わなければ null。要らない要素は計算しない */
    @JvmStatic fun seqParts(v: Any, front: Int, back: Int, rest: Boolean): Array<Any?>? {
        if (v !is org.crpth.cake.ISeq) return null
        val n = front + back
        if (rest && back > 0) {
            val all = v.items()
            if (all.size < n) return null
            return Array(n + 1) { i ->
                if (i < front) all[i] else if (i < n) all[all.size - n + i] else org.crpth.cake.CakeSeq(all.subList(front, all.size - back))
            }
        }
        if (v.knownSize.let { it >= 0 && if (rest) it < n else it != n }) return null
        val out = arrayOfNulls<Any?>(if (rest) n + 1 else n)
        val it = v.iterator()
        for (i in 0..<n) { if (!it.hasNext()) return null; out[i] = it.next() }
        if (rest) out[n] = v.slice(n, -1) else if (it.hasNext()) return null
        return out
    }

    /** Dict の、キー k の値。なければ null */
    @JvmStatic fun dictGet(v: Any, k: Any): Any? = (Operators.member(v, "get", k) as? CakeObject)?.takeIf { it.type.variantName == "Value" }?.cakeField(0)
}

private fun matchMatrix(runtime: CakeRuntime, p: Pattern.Matrix, v: Any, binds: MutableMap<String, Any>): Boolean {
    if (!Matrices.matches(v, p.type.evalAt(runtime), if (p.size) -1 else p.rows, if (p.size) -1 else p.cols)) return false
    fun slot(i: Int) = Matrices.slot(v, p.size, i)
    return p.same.all { (i, j) -> cakeEquals(slot(i), slot(j)) } && p.subs.indices.all { matchPattern(runtime, p.subs[it], slot(it), binds) }
}

/**
 * enum の値 v に対する枝の漏れを検査する: どの枝にも出てこないバリアントがあればエラー。
 * 出てくるバリアントの中身（Value[0] だけ、など）の漏れは、型検査が調べる
 */
fun checkExhaustive(arms: List<MatchArm>, v: Any, isType: (Pattern.Variant) -> Boolean) {
    if (arms.any { it.irrefutable }) return
    val e = ((v as? CakeObject)?.type?.enumOf) ?: return
    val vs = arms.map { it.pattern }.filterIsInstance<Pattern.Variant>()
    val unknown = vs.filter { it.name !in e.variants }
    if (unknown.any(isType)) return
    unknown.firstOrNull()?.let { throw RuntimeException("${e.label} に ${it.name} はありません") }
    val missing = e.variants.keys - vs.map { it.name }.toSet()
    if (missing.isNotEmpty()) throw RuntimeException("match が ${e.label} を網羅していません（足りない: ${missing.joinToString()}）")
}

/** パターン | guard => body */
class MatchArm(val pattern: Pattern, val body: INode, val guard: INode?) {
    /** すべての値に合うか */
    val irrefutable: Boolean get() = guard == null && pattern.irrefutable
    operator fun component1() = pattern
    operator fun component2() = body
    operator fun component3() = guard
}

/** v ~ match { パターン => 式 … }。match { … } だけなら関数 */
class NodeMatch(val arms: List<MatchArm>) : INode {

    init {
        // 枝の値の呼び出しは末尾呼び出し（match 自体が末尾なら、そのまま外へ渡る）
        // 枝が { 文; … } のブロックなら、その最後の文
        for ((_, body) in arms) ((if (body is NodeBlock) body.children.lastOrNull() else body) as? NodeCall)?.tail = true
    }

    /**
     * 値として使う match { … }（v ~ を書かないもの）をコンパイルするときの形: { $m | $m ~ match { … } }
     */
    val lambda: NodeFunction by lazy {
        val call = NodeCall(this, listOf(NodeVar.of(MATCH_PARAM, null).also { it.pos = pos })).also { it.pos = pos }
        NodeFunction(NodeBlock(listOf(call)).also { it.pos = pos }, org.crpth.cake.func.CakeArgument.Single(MATCH_PARAM)).also { it.pos = pos }
    }

    override fun eval(runtime: CakeRuntime): Any {
        val captured = runtime.scope
        return object : org.crpth.cake.func.TailForwarder() {
            override fun runTail(arg: Any): Any = apply(runtime, captured, arg)
        }
    }

    fun apply(runtime: CakeRuntime, captured: Scope, v: Any): Any {
        try {
            checkExhaustive(arms, v) { captured.find(it.name) != null || it.prefix != null }
        } catch (e: RuntimeException) {
            if (e is CakeError) throw e
            throw CakeError(e.message ?: "match", pos)
        }
        for ((p, body, guard) in arms) {
            val binds = LinkedHashMap<String, Any>()
            val saved = runtime.scope
            runtime.scope = captured
            val ok = try {
                matchPattern(runtime, p, v, binds)
            } catch (e: RuntimeException) {
                throw if (e is CakeError) e else CakeError(e.message ?: "match", pos)
            } finally { runtime.scope = saved }
            if (!ok) continue
            val frame = Scope(captured)
            for ((n, x) in binds) frame.declare(n, Variable(false, CakeRuntime.typeOf(x), x))
            runtime.scope = frame
            try {
                if (guard != null) {
                    val c = guard.evalAt(runtime)
                    if (c !is Boolean) throw CakeError("match の条件は Bool である必要があります（渡された値: ${CakeRuntime.typeOf(c).label}）", guard.pos)
                    if (!c) continue
                }
                return body.evalAt(runtime)
            } finally {
                runtime.scope = saved
            }
        }
        throw CakeError("match: どのパターンにも合いません: $v", pos)
    }
}

const val MATCH_PARAM = "\$m"

/** パターンの中の、使わない型の式（enum のバリアントを、レコード型としても探せるように持っているもの）*/
fun unusedTypes(p: Pattern): List<INode> = when (p) {
    is Pattern.Variant -> (if (p.byType) emptyList() else listOf(p.type)) + p.subs.orEmpty().flatMap { unusedTypes(it) }
    is Pattern.Matrix -> p.subs.flatMap { unusedTypes(it) }
    is Pattern.Dict -> p.subs.flatMap { unusedTypes(it) }
    is Pattern.Seq -> p.subs.flatMap { unusedTypes(it) }
    else -> emptyList()
}

/** パターンの中の enum や型を指す式 */
fun prefixes(p: Pattern): List<INode> = when (p) {
    is Pattern.Variant -> listOfNotNull(p.prefix, p.type) + p.subs.orEmpty().flatMap { prefixes(it) }
    is Pattern.Matrix -> listOf(p.type) + p.subs.flatMap { prefixes(it) }
    is Pattern.Dict -> listOf(p.type) + p.subs.flatMap { prefixes(it) }
    is Pattern.Seq -> p.subs.flatMap { prefixes(it) }
    else -> emptyList()
}

/** let パターン: 値 … 合わなければエラー。受け取る名前を宣言する */
class NodePatternDecl(val pattern: Pattern, val init: INode) : INode {

    override fun eval(runtime: CakeRuntime): Any {
        val v = init.evalAt(runtime)
        val binds = LinkedHashMap<String, Any>()
        if (!matchPattern(runtime, pattern, v, binds)) throw RuntimeException("パターン $pattern に合いません: $v")
        for ((n, x) in binds) runtime.scope.declare(n, Variable(false, CakeRuntime.typeOf(x), x))
        return v
    }
}
