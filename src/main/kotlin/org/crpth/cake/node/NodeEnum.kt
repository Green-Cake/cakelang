package org.crpth.cake.node

import org.crpth.cake.CakeError
import org.crpth.cake.values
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
     * Maybe.Value[value] / Value[_] / Null
     *   prefix … enum を指す式（Maybe）。省略すると、値の enum のバリアントを名前で探す
     *   subs   … フィールドのパターン（[...] を書かなければ null: フィールドは見ない）
     */
    class Variant(val prefix: INode?, val name: String, val subs: List<Pattern>?) : Pattern()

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
        else -> emptyList()
    }

    override fun toString(): String = when (this) {
        Wild -> "_"
        is Bind -> name
        is Lit -> if (value is String) "\"$value\"" else value.toString()
        is Variant -> name + (subs?.joinToString(", ", "[", "]") ?: "")
        is Matrix -> {
            val shown = subs.toMutableList()
            for ((i, j) in same) shown[j] = subs[i]
            if (size) shown.joinToString(" x ", "[| ", " |]") else shown.chunked(cols).joinToString("; ", "[| ", " |]") { it.joinToString(", ") }
        }
    }
}

/** v が p に合えば、受け取る名前と値を binds に入れて true */
fun matchPattern(runtime: CakeRuntime, p: Pattern, v: Any, binds: MutableMap<String, Any>): Boolean = when (p) {
    Pattern.Wild -> true
    is Pattern.Bind -> { binds[p.name] = v; true }
    is Pattern.Lit -> cakeEquals(p.value, v)
    is Pattern.Matrix -> matchMatrix(runtime, p, v, binds)
    is Pattern.Variant -> {
        val t = (v as? CakeObject)?.type
        val e = t?.enumOf
        when {
            t == null || e == null || t.variantName != p.name -> false
            p.prefix != null && p.prefix.evalAt(runtime) !== e -> false
            p.subs == null -> true
            else -> {
                if (p.subs.size != t.fields.size) throw RuntimeException("${t.label} のフィールドは ${t.fields.size} 個ですが、パターンは ${p.subs.size} 個です")
                p.subs.indices.all { matchPattern(runtime, p.subs[it], v.values[it], binds) }
            }
        }
    }
}

private fun matchMatrix(runtime: CakeRuntime, p: Pattern.Matrix, v: Any, binds: MutableMap<String, Any>): Boolean {
    if (!Matrices.matches(v, p.type.evalAt(runtime), if (p.size) -1 else p.rows, if (p.size) -1 else p.cols)) return false
    fun slot(i: Int) = Matrices.slot(v, p.size, i)
    return p.same.all { (i, j) -> cakeEquals(slot(i), slot(j)) } && p.subs.indices.all { matchPattern(runtime, p.subs[it], slot(it), binds) }
}

/** enum の値 v に対する arms の網羅を検査する（_ や名前の枝がなく、ないバリアントがあればエラー）*/
fun checkExhaustive(patterns: List<Pattern>, v: Any) {
    if (patterns.any { it.irrefutable }) return
    val e = ((v as? CakeObject)?.type?.enumOf) ?: return
    val vs = patterns.filterIsInstance<Pattern.Variant>()
    vs.firstOrNull { it.name !in e.variants }?.let { throw RuntimeException("${e.label} に ${it.name} はありません") }
    val covered = vs.filter { it.subs == null || it.subs.all { s -> s.irrefutable } }.map { it.name }.toSet()
    val missing = e.variants.keys.filter { it !in covered }
    if (missing.isNotEmpty()) throw RuntimeException("match が ${e.label} を網羅していません（足りない: ${missing.joinToString()}）")
}

/** v ~ match { パターン => 式 … }。match { … } だけなら関数 */
class NodeMatch(val arms: List<Pair<Pattern, INode>>) : INode {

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
            checkExhaustive(arms.map { it.first }, v)
        } catch (e: RuntimeException) {
            if (e is CakeError) throw e
            throw CakeError(e.message ?: "match", pos)
        }
        for ((p, body) in arms) {
            val binds = LinkedHashMap<String, Any>()
            val saved = runtime.scope
            runtime.scope = captured
            val ok = try { matchPattern(runtime, p, v, binds) } finally { runtime.scope = saved }
            if (!ok) continue
            val frame = Scope(captured)
            for ((n, x) in binds) frame.declare(n, Variable(false, CakeRuntime.typeOf(x), x))
            runtime.scope = frame
            try {
                return body.evalAt(runtime)
            } finally {
                runtime.scope = saved
            }
        }
        throw CakeError("match: どのパターンにも合いません: $v", pos)
    }
}

const val MATCH_PARAM = "\$m"

/** パターンの中の enum を指す式 */
fun prefixes(p: Pattern): List<INode> = when (p) {
    is Pattern.Variant -> listOfNotNull(p.prefix) + p.subs.orEmpty().flatMap { prefixes(it) }
    is Pattern.Matrix -> listOf(p.type) + p.subs.flatMap { prefixes(it) }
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
