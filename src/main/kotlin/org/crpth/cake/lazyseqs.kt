package org.crpth.cake

import org.crpth.cake.func.CakeFunction

// ============================================================
// Seq の状態の変化を、元の並びへの参照として持つクラス
//
// 追加（AppendSeq / PrependSeq / ConcatSeq）は、足した分の入れ物を、伸ばしたあとの Seq と共有する。
//   a: x ~ xs、b: y ~ a … a と b は同じ入れ物の、はじめの 1 個と 2 個を見る。b を作っても a は変わらない。
//   a からもう一度足すと（枝分かれ）、入れ物の次の場所は使われているので、入れ物を写す（大きければ、a の上に新しい入れ物を重ねる）。
//   だから、1つずつ足して作るのは全体で要素数に比例する時間で済み、番号でもすぐ引ける。
// ============================================================

abstract class LazySeq : ISeq {
    /** 中身が同じ並びなら等しい（要素は Cake の = で比べる）。@Seq を実装したレコードは、レコードとして比べるので等しくない */
    override fun equals(other: Any?): Boolean = this === other || (other is LazySeq && sameItems(this, other))
    override fun hashCode(): Int = org.crpth.cake.node.Operators.hashOf(this)

    override fun toString() = joinToString(", ", "[", "]")
}

/** 要素を先頭から順に比べる。違う要素が見つかれば、その先は計算しない */
internal fun sameItems(a: ISeq, b: ISeq): Boolean {
    if (a.knownSize >= 0 && b.knownSize >= 0 && a.knownSize != b.knownSize) return false
    val x = a.iterator()
    val y = b.iterator()
    while (x.hasNext()) if (!y.hasNext() || !org.crpth.cake.node.cakeEquals(x.next(), y.next())) return false
    return !y.hasNext()
}

/** 番号で引ける並びを順に読む */
private class IndexIterator(private val s: ISeq, private var i: Int, private val end: Int) : Iterator<Any> {
    override fun hasNext() = i < end
    override fun next(): Any = if (i < end) s.at(i++) else throw NoSuchElementException()
}

/** 枝分かれしたときに、写してしまう入れ物の大きさ */
private const val SMALL = 32

private fun plusSize(a: Int, b: Int) = if (a < 0 || b < 0) -1 else a + b

// ---------- 足す ----------

/** base のあとに buf の n 個 */
class AppendSeq(private val base: ISeq, private val buf: ArrayList<Any>, private val n: Int) : LazySeq() {
    private val head = base.knownSize
    override val knownSize = plusSize(head, n)
    override val indexed get() = base.indexed
    override val stored get() = base.stored
    override val depth = base.depth + 1

    override fun at(i: Int): Any = when {
        head < 0 || i < 0 -> super.at(i)
        i < head -> base.at(i)
        i < head + n -> buf[i - head]
        else -> throw ISeq.outOfRange(i, head + n)
    }

    override fun iterator() = object : Iterator<Any> {
        private val b = base.iterator()
        private var k = 0
        override fun hasNext() = b.hasNext() || k < n
        override fun next(): Any = if (b.hasNext()) b.next() else if (k < n) buf[k++] else throw NoSuchElementException()
    }

    override fun appended(x: Any): ISeq {
        synchronized(buf) {
            if (buf.size == n) { buf.add(x); return AppendSeq(base, buf, n + 1) }
            if (n <= SMALL) return AppendSeq(base, ArrayList(buf.subList(0, n)).also { it.add(x) }, n + 1)
        }
        return super.appended(x)
    }

    override fun fillTo(out: ArrayList<Any>) { base.fillTo(out); out.addAll(buf.subList(0, n)) }

    override fun joined(o: ISeq): ISeq =
        if (base is ConcatSeq && o.knownSize != 0) base.joined(CakeSeq(ArrayList(buf.subList(0, n)))).joined(o) else super.joined(o)

    override fun slice(from: Int, to: Int): ISeq {
        val size = knownSize
        if (from == 0 && size >= 0 && to in head..<size) return if (to == head) base else AppendSeq(base, buf, to - head)
        return super.slice(from, to)
    }
}

/** buf の n 個を逆順に、そのあとに base */
class PrependSeq(private val base: ISeq, private val buf: ArrayList<Any>, private val n: Int) : LazySeq() {
    override val knownSize = plusSize(base.knownSize, n)
    override val indexed get() = base.indexed
    override val stored get() = base.stored
    override val depth = base.depth + 1

    override fun at(i: Int): Any = if (i < 0) super.at(i) else if (i < n) buf[n - 1 - i] else base.at(i - n)

    override fun iterator() = object : Iterator<Any> {
        private val b = base.iterator()
        private var k = n
        override fun hasNext() = k > 0 || b.hasNext()
        override fun next(): Any = if (k > 0) buf[--k] else b.next()
    }

    override fun prepended(x: Any): ISeq {
        synchronized(buf) {
            if (buf.size == n) { buf.add(x); return PrependSeq(base, buf, n + 1) }
            if (n <= SMALL) return PrependSeq(base, ArrayList(buf.subList(0, n)).also { it.add(x) }, n + 1)
        }
        return super.prepended(x)
    }

    override fun appended(x: Any): ISeq = PrependSeq(base.appended(x), buf, n)

    override fun fillTo(out: ArrayList<Any>) { for (k in n - 1 downTo 0) out.add(buf[k]); base.fillTo(out) }

    override fun slice(from: Int, to: Int): ISeq = when {
        to < 0 && from in 1..<n -> PrependSeq(base, buf, n - from)
        to < 0 && from >= n -> base.slice(from - n, -1)
        else -> super.slice(from, to)
    }
}

/** parts の n 個をつないだもの。ends は、それぞれの終わりの番号（大きさの分からないものから先は -1）*/
class ConcatSeq private constructor(
    private val parts: ArrayList<ISeq>, private val ends: ArrayList<Int>, private val n: Int,
    override val indexed: Boolean, override val stored: Boolean, override val depth: Int,
) : LazySeq() {
    override val knownSize: Int = ends[n - 1]

    override fun at(i: Int): Any {
        if (knownSize < 0 || i < 0) return super.at(i)
        if (i >= knownSize) throw ISeq.outOfRange(i, knownSize)
        var lo = 0
        var hi = n - 1
        while (lo < hi) { val m = (lo + hi) / 2; if (i < ends[m]) hi = m else lo = m + 1 }
        return parts[lo].at(if (lo == 0) i else i - ends[lo - 1])
    }

    override fun iterator() = object : NextIterator() {
        private var p = 0
        private var cur: Iterator<Any> = parts[0].iterator()
        override fun computeNext() {
            while (!cur.hasNext()) { if (++p >= n) return done(); cur = parts[p].iterator() }
            setNext(cur.next())
        }
    }

    override fun fillTo(out: ArrayList<Any>) { for (p in 0..<n) parts[p].fillTo(out) }

    override fun joined(o: ISeq): ISeq {
        if (o.knownSize == 0) return this
        synchronized(parts) {
            if (parts.size == n) {
                val s = o.settled()
                parts.add(s)
                ends.add(plusSize(knownSize, s.knownSize))
                return ConcatSeq(parts, ends, n + 1, indexed && s.indexed, stored && s.stored, maxOf(depth, s.depth + 1))
            }
        }
        return super.joined(o)
    }

    companion object {
        fun of(a: ISeq, b: ISeq): ISeq = ConcatSeq(arrayListOf(a), arrayListOf(a.knownSize), 1, a.indexed, a.stored, a.depth + 1).joined(b)
    }
}

// ---------- 切り出す・置き換える ----------

/** 番号で引ける base の from から to の手前まで */
class SubSeq(private val base: ISeq, private val from: Int, private val to: Int) : LazySeq() {
    override val knownSize get() = to - from
    override val indexed get() = true
    override val stored get() = base.stored
    override val depth = base.depth + 1
    override fun at(i: Int): Any = if (i in 0..<to - from) base.at(from + i) else throw ISeq.outOfRange(i, to - from)
    override fun iterator(): Iterator<Any> = IndexIterator(base, from, to)
    override fun fillTo(out: ArrayList<Any>) { if (base is CakeSeq) out.addAll(base.list.subList(from, to)) else super.fillTo(out) }

    override fun slice(from: Int, to: Int): ISeq {
        val t = if (to < 0) this.to else minOf(this.to, this.from + to)
        return if (this.from + from >= t) CakeSeq.EMPTY else SubSeq(base, this.from + from, t)
    }

    // 先頭を捨てながら末尾に足す（待ち行列）: 元の並びに足して、見る範囲をずらす
    override fun appended(x: Any): ISeq = when {
        !stored || to != base.knownSize -> super.appended(x)
        from > 256 && from > 2 * (to - from) -> CakeSeq(items()).appended(x) // 捨てた分を持ち続けない
        else -> base.appended(x).let { if (it.depth > ISeq.MAX_DEPTH) super.appended(x) else SubSeq(it, from, to + 1) }
    }
}

/** 番号で引けない base の from から to の手前まで（to が負なら最後まで）*/
class RangeSeq(private val base: ISeq, private val from: Int, private val to: Int) : LazySeq() {
    override val knownSize = base.knownSize.let { if (it < 0) -1 else maxOf(0, (if (to < 0) it else minOf(it, to)) - from) }
    override val depth = base.depth + 1
    override fun iterator(): Iterator<Any> = object : NextIterator() {
        private val b = base.iterator()
        private var k = 0
        override fun computeNext() {
            while (k < from && b.hasNext()) { b.next(); k++ }
            if ((to >= 0 && k >= to) || !b.hasNext()) return done()
            k++
            setNext(b.next())
        }
    }
    override fun slice(from: Int, to: Int): ISeq {
        val t = if (to < 0) this.to else (this.from + to).let { if (this.to < 0) it else minOf(it, this.to) }
        return if (t >= 0 && this.from + from >= t) CakeSeq.EMPTY else RangeSeq(base, this.from + from, t)
    }
}

/** base の、changes にある番号の要素を置き換えたもの */
class SetSeq private constructor(private val base: ISeq, private val changes: Map<Int, Any>) : LazySeq() {
    override val knownSize get() = base.knownSize
    override val indexed get() = base.indexed
    override val stored get() = base.stored
    override val depth = base.depth + 1
    override fun at(i: Int): Any = changes[i]?.takeIf { knownSize < 0 || i < knownSize } ?: base.at(i)
    override fun iterator(): Iterator<Any> =
        if (indexed && knownSize >= 0) IndexIterator(this, 0, knownSize)
        else object : Iterator<Any> {
            private val b = base.iterator()
            private var k = 0
            override fun hasNext() = b.hasNext().also { if (!it) changes.keys.firstOrNull { c -> c >= k }?.let { c -> throw ISeq.outOfRange(c, k) } }
            override fun next(): Any { val x = b.next(); return changes[k++] ?: x }
        }

    override fun fillTo(out: ArrayList<Any>) {
        if (knownSize < 0) return super.fillTo(out)
        val start = out.size
        base.fillTo(out)
        for ((i, x) in changes) out[start + i] = x
    }

    companion object {
        fun of(s: ISeq, i: Int, x: Any): ISeq {
            if (i < 0 || (s.knownSize in 0..i)) throw ISeq.outOfRange(i, s.knownSize)
            val (base, old) = if (s is SetSeq) s.base to s.changes else s.settled() to emptyMap()
            // 変更が多くなったらまとめる（変更の写しと、全体の写しの手間がつりあうところで）
            if (base.stored && old.size >= maxOf(ISeq.MAX_DEPTH, kotlin.math.sqrt(base.knownSize.toDouble()).toInt())) return CakeSeq(s.items().toMutableList().also { it[i] = x }) // 変更が多ければまとめる
            return SetSeq(base, old + (i to x))
        }
    }
}

/** base の i 番目を除いたもの */
fun removed(s: ISeq, i: Int): ISeq {
    if (i < 0 || (s.knownSize in 0..i)) throw ISeq.outOfRange(i, s.knownSize)
    return if (s.knownSize >= 0) s.slice(0, i).joined(s.slice(i + 1, -1))
    else WholeSeq(s) { l -> l.toMutableList().also { it.removeAt(i) } }
}

/** 番号で引ける base の逆順 */
class ReverseSeq(private val base: ISeq) : LazySeq() {
    override val knownSize get() = base.knownSize
    override val indexed get() = true
    override val stored get() = base.stored
    override val depth = base.depth + 1
    override fun at(i: Int): Any = if (i in 0..<knownSize) base.at(knownSize - 1 - i) else throw ISeq.outOfRange(i, knownSize)
    override fun iterator(): Iterator<Any> = IndexIterator(this, 0, knownSize)
}

// ---------- 関数を当てる（使うたびに計算し直す）----------

class MapSeq(private val base: ISeq, private val f: CakeFunction) : LazySeq() {
    override val knownSize get() = base.knownSize
    override val indexed get() = base.indexed
    override val depth = base.depth + 1
    override fun at(i: Int): Any = f.run(base.at(i))
    override fun iterator() = object : Iterator<Any> {
        private val b = base.iterator()
        override fun hasNext() = b.hasNext()
        override fun next(): Any = f.run(b.next())
    }
}

class MapIndexedSeq(private val base: ISeq, private val f: CakeFunction) : LazySeq() {
    override val knownSize get() = base.knownSize
    override val indexed get() = base.indexed
    override val depth = base.depth + 1
    private fun call(i: Int, x: Any): Any = (f.run(i) as? CakeFunction ?: throw RuntimeException("mapIndexed に渡す関数は、番号と要素の 2 つを受け取る必要があります")).run(x)
    override fun at(i: Int): Any = call(i, base.at(i))
    override fun iterator() = object : Iterator<Any> {
        private val b = base.iterator()
        private var k = 0
        override fun hasNext() = b.hasNext()
        override fun next(): Any = call(k++, b.next())
    }
}

class FilterSeq(private val base: ISeq, private val f: CakeFunction) : LazySeq() {
    override val depth = base.depth + 1
    override fun iterator() = object : NextIterator() {
        private val b = base.iterator()
        override fun computeNext() {
            while (b.hasNext()) { val x = b.next(); if (SeqOps.bool(f.run(x))) return setNext(x) }
            done()
        }
    }
}

class FlatMapSeq(private val base: ISeq, private val f: CakeFunction) : LazySeq() {
    override val depth = base.depth + 1
    override fun iterator() = object : NextIterator() {
        private val b = base.iterator()
        private var cur: Iterator<Any>? = null
        override fun computeNext() {
            while (cur?.hasNext() != true) { if (!b.hasNext()) return done(); cur = SeqOps.seq(f.run(b.next())).iterator() }
            setNext(cur!!.next())
        }
    }
}

class DistinctSeq(private val base: ISeq) : LazySeq() {
    override val depth = base.depth + 1
    override val stored get() = false
    override fun iterator(): Iterator<Any> { val seen = HashSet<Any>(); return base.asSequence().filter { seen.add(it) }.iterator() }
}

class ChunkedSeq(private val base: ISeq, private val n: Int) : LazySeq() {
    init { if (n <= 0) throw RuntimeException("chunked の大きさは 1 以上である必要があります: $n") }
    override val knownSize = base.knownSize.let { if (it < 0) -1 else (it + n - 1) / n }
    override val depth = base.depth + 1
    override fun iterator() = object : Iterator<Any> {
        private val b = base.iterator()
        override fun hasNext() = b.hasNext()
        override fun next(): Any { val out = ArrayList<Any>(); while (out.size < n && b.hasNext()) out.add(b.next()); return CakeSeq(out) }
    }
}

/** [a の i 番目, b の i 番目] の並び（短い方に合わせる）*/
class ZipSeq(private val a: ISeq, private val b: ISeq) : LazySeq() {
    override val knownSize = if (a.knownSize < 0 || b.knownSize < 0) -1 else minOf(a.knownSize, b.knownSize)
    override val indexed get() = a.indexed && b.indexed
    override val stored get() = a.stored && b.stored
    override val depth = maxOf(a.depth, b.depth) + 1
    override fun at(i: Int): Any = if (knownSize in 0..i) throw ISeq.outOfRange(i, knownSize) else CakeSeq(listOf(a.at(i), b.at(i)))
    override fun iterator() = object : Iterator<Any> {
        private val x = a.iterator()
        private val y = b.iterator()
        override fun hasNext() = x.hasNext() && y.hasNext()
        override fun next(): Any = CakeSeq(listOf(x.next(), y.next()))
    }
}

/**
 * 全部の要素がそろわないと作れない並び（並べ替えなど）。最初の要素を使うときに計算する。
 * pure … op が Cake の関数を呼ばない。計算済みの値から作るなら結果は変わらないので、1度だけ計算する
 */
class WholeSeq(private val base: ISeq, private val sameSize: Boolean = false, pure: Boolean = true, private val op: (List<Any>) -> List<Any>) : LazySeq() {
    private val keep = pure && base.stored
    private var done: List<Any>? = null
    private fun result(): List<Any> = done ?: op(base.items()).also { if (keep) done = it }
    override val knownSize get() = if (sameSize) base.knownSize else done?.size ?: -1
    override val indexed get() = keep && sameSize
    override val stored get() = keep
    override val depth = base.depth + 1
    override fun at(i: Int): Any = result()[i]
    override fun iterator(): Iterator<Any> = result().iterator()
}

// ---------- 元になる並び ----------

/** a..b の範囲 */
class IntRangeSeq(private val p: IntProgression) : LazySeq() {
    override val knownSize = if (p.isEmpty()) 0 else ((p.last.toLong() - p.first) / p.step + 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    override val indexed get() = true
    override val stored get() = true
    override fun at(i: Int): Any = if (i in 0..<knownSize) p.first + i * p.step else throw ISeq.outOfRange(i, knownSize)
    override fun iterator(): Iterator<Any> = p.iterator()
}

/** #(a, b, c): 要素の式を、使うときに計算する */
class ItemsSeq(override val knownSize: Int, private val item: (Int) -> Any) : LazySeq() {
    override val indexed get() = true
    override fun at(i: Int): Any = if (i in 0..<knownSize) item(i) else throw ISeq.outOfRange(i, knownSize)
    override fun iterator(): Iterator<Any> = IndexIterator(this, 0, knownSize)
}

/** Kotlin / Java の並び（ファイルの行など）*/
class SourceSeq(private val source: Sequence<Any?>) : LazySeq() {
    override fun iterator(): Iterator<Any> = source.map { it ?: Unit }.iterator()
}
