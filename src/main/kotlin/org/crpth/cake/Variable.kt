package org.crpth.cake

import org.crpth.cake.func.CakeFunction
import org.crpth.cake.func.SelfChained
import org.crpth.cake.func.selfChainLength
import org.crpth.cake.type.CakeType

sealed interface IVariable {

    val mutable: Boolean

    fun getType(typeArgs: List<CakeType> = emptyList()): CakeType

    fun getValue(typeArgs: List<CakeType> = emptyList()): Any

}

class Variable(override val mutable : Boolean, val type: CakeType, var value: Any) : IVariable {

    override fun getType(typeArgs: List<CakeType>) = type

    override fun getValue(typeArgs: List<CakeType>) = value

}

data class ValueTyped(val type: CakeType, val value: Any)

class VariableOverloaded(typeArgs: List<CakeType>, value: ValueTyped) : IVariable {

    private val table = linkedMapOf(typeArgs to value)
    val values: Map<List<CakeType>, ValueTyped> get() = table

    /** 候補を足すか置き換えるたびに増える（OverloadSite が、覚えた結果を捨てるため）*/
    var version = 0
        private set

    fun put(typeArgs: List<CakeType>, value: ValueTyped) {
        table[typeArgs] = value
        version++
    }

    /** typeArgs の候補を除いた写し。1 つも残らなければ null */
    fun without(typeArgs: List<CakeType>?): VariableOverloaded? {
        var copy: VariableOverloaded? = null
        for ((k, v) in table) if (k != typeArgs) copy?.put(k, v) ?: run { copy = VariableOverloaded(k, v) }
        return copy
    }

    override val mutable : Boolean = false

    fun getDefaultValue() = getValue(emptyList())

    override fun getType(typeArgs: List<CakeType>) = values[typeArgs]?.type ?: throw RuntimeException("No overloaded variable matched with the specified type arguments: $typeArgs")

    /**
     * typeArgs に合う候補の値。
     *   typeArgs が空（f を値として使う）、または途中までの型で候補が1つに決まらない
     *   … 引数を受け取りながら候補を選ぶ関数（OverloadDispatcher）を返す
     */
    override fun getValue(typeArgs: List<CakeType>): Any {
        if (typeArgs.isEmpty()) return OverloadDispatcher(this)
        return when (val r = select(typeArgs)) {
            is OverloadChoice.Chosen -> candidate(r.index)
            OverloadChoice.Ambiguous -> OverloadDispatcher(this)
            is OverloadChoice.Conflict -> throw RuntimeException(conflictText(typeArgs, r))
            else -> throw RuntimeException("型引数に合う候補がありません: ${typeArgs.joinToString { it.label }}。候補：${candidatesText()}")
        }
    }

    fun select(typeArgs: List<CakeType>): OverloadChoice {
        val nothing = CakeRuntime.NothingType // 部分適用の _ の位置（何でもよい）
        return selectOverload(
            values.keys.toList(), typeArgs,
            eq = { k, a -> k == a },
            assign = { k, a -> a == nothing || k.assignableFrom(a) },
            keyAssign = { k, other -> k.assignableFrom(other) },
            open = { a -> a == nothing },
        )
    }

    fun conflictText(typeArgs: List<CakeType>, c: OverloadChoice.Conflict) =
        overloadConflict(typeArgs.joinToString { it.label }, c.indices.map { i -> values.keys.elementAt(i).joinToString { it.label } })

    fun candidate(index: Int): Any = values.values.elementAt(index).value

    /** すべての候補で同じなら、その self の位置（obj$m 用）*/
    val selfChain: Int get() = values.values.map { selfChainLength(it.value) }.distinct().singleOrNull() ?: 0

    fun candidatesText() = values.keys.joinToString { k -> k.joinToString(", ", "<", ">") { it.label } }



}

// ============================================================
// オーバーロードの選び方（インタプリタと型検査器で共通）
// ============================================================

/**
 * コンパイル版で、実行時に候補を選ぶ呼び出しの場所（NodeCall）ごとに覚えておく、引数の型と選んだ関数の組。
 * 変えずに作り直すので、ほかのスレッドから読んでもよい。
 */
class OverloadSite private constructor(
    private val of: VariableOverloaded,
    private val version: Int,
    private val keys: Array<Array<Any>>,
    private val found: Array<Any>,
) {

    private fun fresh(v: VariableOverloaded) = v === of && v.version == version

    /** 覚えていれば、その関数 */
    fun find(v: VariableOverloaded, args: Array<Any?>): Any? {
        if (!fresh(v)) return null
        next@ for (i in keys.indices) {
            val k = keys[i]
            for (j in k.indices) if (keyOf(args[j]!!) !== k[j]) continue@next
            return found[i]
        }
        return null
    }

    companion object {

        private const val MAX = 4

        /** CakeRuntime.typeOf が同じ型になるものは、同じ値になる */
        private fun keyOf(v: Any): Any = if (v is CakeObject) v.type else v.javaClass

        /** v の候補から選ぶ前の version と、選んだ f を覚えたもの。覚えられなければ old のまま */
        fun remember(old: OverloadSite?, v: VariableOverloaded, version: Int, args: Array<Any?>, f: Any): OverloadSite? {
            if (v.version != version) return old
            // 型の本体を実行している途中は、実装した trait がまだそろっていない
            if (args.any { it is CakeObject && it.type.initializing }) return old
            val key = Array(args.size) { keyOf(args[it]!!) }
            if (old == null || !old.fresh(v)) return OverloadSite(v, version, arrayOf(key), arrayOf(f))
            if (old.keys.size >= MAX) return old
            return OverloadSite(v, version, old.keys + key, old.found + f)
        }
    }
}

sealed interface OverloadChoice {
    data class Chosen(val index: Int) : OverloadChoice
    data object None : OverloadChoice
    data object Ambiguous : OverloadChoice
    /** 引数はそろっているが、どれも同じくらい合っていて選べない（indices は、その候補）*/
    data class Conflict(val indices: List<Int>) : OverloadChoice
    /** 静的には決められない（実行時に選ぶ）*/
    data object Unknown : OverloadChoice
}

fun overloadConflict(actual: String, candidates: List<String>) =
    "オーバーロードの候補を1つに決められません（引数の型: $actual）。同じくらい合う候補：${candidates.joinToString { "<$it>" }}"

/**
 * 実際の型の並び actual に合う候補（keys の番号）を選ぶ。keys は宣言した順。
 *   1. 型引数がすべて等しい候補
 *   2. 数が同じで、各位置に代入できる候補のうち、最も具体的なもの（他のどの候補にも代入できる）。
 *      なければ Conflict。ただし、まだ分からない引数（部分適用の _。open が true）があれば、値がそろうまで待つ（Ambiguous）
 *   3. actual の方が短いとき（途中までの適用）: 先頭がすべて代入できる候補がちょうど1つならそれ
 * assign が null を返したら「静的には分からない」として Unknown を返す。
 */
fun <K, A> selectOverload(
    keys: List<List<K>>,
    actual: List<A>,
    eq: (K, A) -> Boolean,
    assign: (K, A) -> Boolean?,
    keyAssign: (K, K) -> Boolean,
    open: (A) -> Boolean = { false },
): OverloadChoice {
    val n = actual.size
    keys.indexOfFirst { k -> k.size == n && k.indices.all { eq(k[it], actual[it]) } }
        .takeIf { it >= 0 }?.let { return OverloadChoice.Chosen(it) }

    fun fits(k: List<K>, m: Int): Boolean? {
        for (j in 0 until m) when (assign(k[j], actual[j])) {
            false -> return false
            null -> return null
            true -> {}
        }
        return true
    }

    val applicable = ArrayList<Int>()
    for ((i, k) in keys.withIndex()) {
        if (k.size != n) continue
        when (fits(k, n)) {
            true -> applicable += i
            null -> return OverloadChoice.Unknown
            false -> {}
        }
    }
    if (applicable.isNotEmpty()) {
        fun moreSpecific(x: List<K>, y: List<K>) = x.indices.all { keyAssign(y[it], x[it]) }
        val best = applicable.firstOrNull { i -> applicable.all { j -> i == j || moreSpecific(keys[i], keys[j]) } }
        if (best != null) return OverloadChoice.Chosen(best)
        if (actual.any(open)) return OverloadChoice.Ambiguous
        // ほかの候補より明らかに広いものは、エラー文に出さない
        return OverloadChoice.Conflict(applicable.filter { i ->
            applicable.none { j -> i != j && moreSpecific(keys[j], keys[i]) && !moreSpecific(keys[i], keys[j]) }
        })
    }

    val prefix = ArrayList<Int>()
    for ((i, k) in keys.withIndex()) {
        if (k.size <= n) continue
        when (fits(k, n)) {
            true -> prefix += i
            null -> return OverloadChoice.Unknown
            false -> {}
        }
    }
    return when (prefix.size) {
        0 -> OverloadChoice.None
        1 -> OverloadChoice.Chosen(prefix[0])
        else -> OverloadChoice.Ambiguous
    }
}

/**
 * オーバーロードした名前を値として使ったときの関数。
 * 引数を1つずつ受け取り、その実行時の型で候補が決まったら、受け取った引数を候補に渡す。
 */
class OverloadDispatcher(
    private val v: VariableOverloaded,
    private val got: List<Any> = emptyList(),
) : CakeFunction, SelfChained {

    override val selfChain: Int get() = if (got.isEmpty()) v.selfChain else 0

    override fun run(arg: Any): Any {
        val all = got + arg
        val types = all.map { CakeRuntime.typeOf(it) }
        return when (val r = v.select(types)) {
            is OverloadChoice.Chosen -> {
                var cur: Any = v.candidate(r.index)
                for (a in all) cur = (cur as? CakeFunction ?: throw RuntimeException("関数ではありません: $cur")).run(a)
                cur
            }
            OverloadChoice.Ambiguous -> OverloadDispatcher(v, all) // まだ決まらない: 次の引数を待つ
            is OverloadChoice.Conflict -> throw RuntimeException(v.conflictText(types, r))
            else -> throw RuntimeException(
                "引数の型（${all.joinToString { CakeRuntime.typeOf(it).label }}）に合う候補がありません。候補：${v.candidatesText()}"
            )
        }
    }
}
