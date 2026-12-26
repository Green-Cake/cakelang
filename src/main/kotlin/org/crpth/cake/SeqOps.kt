package org.crpth.cake

import org.crpth.cake.func.CakeFunction
import org.crpth.cake.func.SelfChained
import org.crpth.cake.node.cakeCompare
import org.crpth.cake.node.cakeEquals
import org.crpth.cake.node.plus
import org.crpth.cake.type.BuiltinMaybe

/**
 * Seq の関数（xs$map など）の中身。引数は Cake と同じ順で、self が最後。
 * コンパイル版は、xs が Seq だと静的に分かれば、ここのメソッドを直接呼ぶ。
 */
object SeqOps {

    fun fn(f: Any): CakeFunction = f as? CakeFunction ?: throw RuntimeException("関数が必要です: $f")
    fun seq(v: Any): ISeq = seqOf(v) ?: throw RuntimeException("Seq が必要です: $v")
    private fun int(v: Any): Int = (v as? Number)?.toInt() ?: throw RuntimeException("Int が必要です: $v")
    fun bool(v: Any): Boolean = v as? Boolean ?: throw RuntimeException("Bool が必要です: $v")
    private fun call2(f: CakeFunction, a: Any, b: Any): Any = fn(f.run(a)).run(b)
    private fun count(n: Any, what: String): Int = int(n).also { if (it < 0) throw RuntimeException("$what の数は 0 以上である必要があります: $it") }

    /** ないかもしれない値: あれば Maybe.Value、なければ Maybe.Null */
    private fun maybe(v: Any?): Any = BuiltinMaybe.of(v)

    private val byCake = Comparator<Any> { a, b -> cakeCompare(a, b) }

    // ---- 大きさと要素 ----
    @JvmStatic fun size(self: Any): Any = seq(self).length()
    @JvmStatic fun isEmpty(self: Any): Any = seq(self).let { if (it.knownSize >= 0) it.knownSize == 0 else !it.iterator().hasNext() }
    @JvmStatic fun first(self: Any): Any = maybe(seq(self).firstOrNull())
    @JvmStatic fun last(self: Any): Any = seq(self).let { s -> maybe(if (s.indexed && s.knownSize > 0) s.at(s.knownSize - 1) else s.lastOrNull()) }
    @JvmStatic fun get(i: Any, self: Any): Any {                                      // 範囲外は Maybe.Null
        val k = int(i)
        val s = seq(self)
        return maybe(if (s.indexed && s.knownSize >= 0) (if (k in 0..<s.knownSize) s.at(k) else null) else s.elementAtOrNull(k))
    }
    @JvmStatic fun contains(x: Any, self: Any): Any = seq(self).any { cakeEquals(it, x) }
    @JvmStatic fun indexOf(x: Any, self: Any): Any = seq(self).indexOfFirst { cakeEquals(it, x) } // なければ -1

    // ---- 切り出しと組み立て ----
    @JvmStatic fun take(n: Any, self: Any): Any = seq(self).slice(0, count(n, "take"))
    @JvmStatic fun drop(n: Any, self: Any): Any = seq(self).slice(count(n, "drop"), -1)
    @JvmStatic fun takeLast(n: Any, self: Any): Any {
        val k = count(n, "takeLast")
        val s = seq(self)
        return if (s.knownSize >= 0) s.slice(maxOf(0, s.knownSize - k), -1) else WholeSeq(s) { it.takeLast(k) }
    }
    @JvmStatic fun dropLast(n: Any, self: Any): Any {
        val k = count(n, "dropLast")
        val s = seq(self)
        return if (s.knownSize >= 0) s.slice(0, maxOf(0, s.knownSize - k)) else WholeSeq(s) { it.dropLast(k) }
    }
    @JvmStatic fun append(x: Any, self: Any): Any = seq(self).appended(x)
    @JvmStatic fun prepend(x: Any, self: Any): Any = seq(self).prepended(x)
    @JvmStatic fun concat(o: Any, self: Any): Any = seq(self).joined(seq(o))
    @JvmStatic fun set(i: Any, x: Any, self: Any): Any = SetSeq.of(seq(self), int(i), x)
    @JvmStatic fun removeAt(i: Any, self: Any): Any = removed(seq(self), int(i))
    @JvmStatic fun reverse(self: Any): Any = seq(self).let { if (it.indexed && it.knownSize >= 0) ReverseSeq(it.settled()) else WholeSeq(it, true) { l -> l.asReversed() } }
    @JvmStatic fun distinct(self: Any): Any = DistinctSeq(seq(self))
    @JvmStatic fun chunked(n: Any, self: Any): Any = ChunkedSeq(seq(self), int(n))
    @JvmStatic fun zip(o: Any, self: Any): Any = ZipSeq(seq(self), seq(o))

    // ---- 並べ替え ----
    @JvmStatic fun sort(self: Any): Any = WholeSeq(seq(self), true) { it.sortedWith(byCake) }
    @JvmStatic fun sortDesc(self: Any): Any = WholeSeq(seq(self), true) { it.sortedWith(byCake.reversed()) }
    @JvmStatic fun sortBy(f: Any, self: Any): Any = sorted(fn(f), seq(self), byCake)
    @JvmStatic fun sortByDesc(f: Any, self: Any): Any = sorted(fn(f), seq(self), byCake.reversed())
    // 比べる値は、要素ごとに1度だけ計算する
    private fun sorted(f: CakeFunction, s: ISeq, order: Comparator<Any>): Any =
        WholeSeq(s, true, pure = false) { l -> l.map { f.run(it) to it }.sortedWith { a, b -> order.compare(a.first, b.first) }.map { it.second } }

    // ---- 関数を渡すもの ----
    @JvmStatic fun map(f: Any, self: Any): Any = MapSeq(seq(self), fn(f))
    @JvmStatic fun mapIndexed(f: Any, self: Any): Any = MapIndexedSeq(seq(self), fn(f))
    @JvmStatic fun flatMap(f: Any, self: Any): Any = FlatMapSeq(seq(self), fn(f))
    @JvmStatic fun filter(f: Any, self: Any): Any = FilterSeq(seq(self), fn(f))
    @JvmStatic fun each(f: Any, self: Any): Any { val g = fn(f); for (x in seq(self)) g.run(x); return self } // self を返す
    @JvmStatic fun count(f: Any, self: Any): Any { val g = fn(f); return seq(self).count { bool(g.run(it)) } }
    @JvmStatic fun any(f: Any, self: Any): Any { val g = fn(f); return seq(self).any { bool(g.run(it)) } }
    @JvmStatic fun all(f: Any, self: Any): Any { val g = fn(f); return seq(self).all { bool(g.run(it)) } }
    @JvmStatic fun find(f: Any, self: Any): Any { val g = fn(f); return maybe(seq(self).firstOrNull { bool(g.run(it)) }) }
    @JvmStatic fun fold(init: Any, f: Any, self: Any): Any { val g = fn(f); return seq(self).fold(init) { acc, x -> call2(g, acc, x) } }
    @JvmStatic fun reduce(f: Any, self: Any): Any {                                  // 空なら Maybe.Null
        val g = fn(f)
        val it = seq(self).iterator()
        if (!it.hasNext()) return maybe(null)
        var acc = it.next()
        while (it.hasNext()) acc = call2(g, acc, it.next())
        return maybe(acc)
    }
    // (キー, その要素の Seq) の Seq。キーは最初に出てきた順
    @JvmStatic fun groupBy(f: Any, self: Any): Any {
        val g = fn(f)
        val groups = LinkedHashMap<Any, MutableList<Any>>()
        for (x in seq(self)) groups.getOrPut(g.run(x)) { ArrayList() } += x
        return CakeSeq(groups.map { (k, v) -> CakeSeq(listOf(k, CakeSeq(v))) })
    }
    // (キー, 個数) の Seq。キーは最初に出てきた順
    @JvmStatic fun countBy(f: Any, self: Any): Any {
        val g = fn(f)
        val counts = LinkedHashMap<Any, Int>()
        for (x in seq(self)) counts.merge(g.run(x), 1, Int::plus)
        return CakeSeq(counts.map { (k, n) -> CakeSeq(listOf(k, n)) })
    }

    // ---- 集計 ----
    @JvmStatic fun sum(self: Any): Any = seq(self).fold(0 as Number) { acc, x -> acc.plus(x as? Number ?: throw RuntimeException("数ではありません: $x")) }
    @JvmStatic fun mean(self: Any): Any {
        var n = 0
        var t = 0.0
        for (x in seq(self)) { t += (x as? Number ?: throw RuntimeException("数ではありません: $x")).toDouble(); n++ }
        return maybe(if (n == 0) null else t / n)
    }
    @JvmStatic fun min(self: Any): Any = maybe(seq(self).minWithOrNull(byCake))
    @JvmStatic fun max(self: Any): Any = maybe(seq(self).maxWithOrNull(byCake))
    @JvmStatic fun join(sep: Any, self: Any): Any = seq(self).joinToString(sep.toString()) // (", ") ~ xs$join

    /** 名前 → self を含む引数の数と、関数の値として使うときの呼び出し */
    class Op(val arity: Int, val call: (List<Any>) -> Any)

    private fun one(f: (Any) -> Any) = Op(1) { a -> f(a[0]) }
    private fun two(f: (Any, Any) -> Any) = Op(2) { a -> f(a[0], a[1]) }
    private fun three(f: (Any, Any, Any) -> Any) = Op(3) { a -> f(a[0], a[1], a[2]) }

    val table: Map<String, Op> = linkedMapOf(
        "size" to one(::size), "isEmpty" to one(::isEmpty), "first" to one(::first), "last" to one(::last),
        "get" to two(::get), "contains" to two(::contains), "indexOf" to two(::indexOf),
        "take" to two(::take), "takeLast" to two(::takeLast), "drop" to two(::drop), "dropLast" to two(::dropLast),
        "append" to two(::append), "prepend" to two(::prepend), "concat" to two(::concat), "set" to three(::set), "removeAt" to two(::removeAt),
        "reverse" to one(::reverse), "distinct" to one(::distinct), "chunked" to two(::chunked), "zip" to two(::zip),
        "sort" to one(::sort), "sortDesc" to one(::sortDesc), "sortBy" to two(::sortBy), "sortByDesc" to two(::sortByDesc),
        "map" to two(::map), "mapIndexed" to two(::mapIndexed), "flatMap" to two(::flatMap), "filter" to two(::filter),
        "each" to two(::each), "count" to two { a: Any, b: Any -> count(a, b) }, "any" to two(::any), "all" to two(::all), "find" to two(::find),
        "fold" to three(::fold), "reduce" to two(::reduce), "groupBy" to two(::groupBy), "countBy" to two(::countBy),
        "sum" to one(::sum), "mean" to one(::mean), "min" to one(::min), "max" to one(::max), "join" to two(::join),
    )
}

/** self を最後に受け取る、Kotlin で書いた namespace のメンバー（引数は1つずつ届く）*/
class SelfMethod(override val selfChain: Int, private val body: (List<Any>) -> Any) : CakeFunction, SelfChained {
    override fun run(arg: Any): Any = step(listOf(arg))

    private fun step(args: List<Any>): Any =
        if (args.size == selfChain) body(args)
        else object : CakeFunction {
            override fun run(arg: Any): Any = step(args + arg)
        }
}
