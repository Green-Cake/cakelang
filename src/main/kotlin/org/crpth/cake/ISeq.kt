package org.crpth.cake

import org.crpth.cake.func.CakeFunction

/**
 * Seq（要素の並び）。Cake では組み込みの trait、JVM では interface。
 *
 *   はじめから値をリストで持つもの … CakeSeq
 *   追加・連結・切り出し          … AppendSeq、PrependSeq、ConcatSeq、SubSeq など（元の並びはコピーしない）
 *   関数を当てたもの              … MapSeq、FilterSeq など（要素を使うときに計算し、使うたびに計算し直す）
 *   Cake のレコード               … @Seq { impl let iterator: … } を書いた型（CakeRecordSeq）
 *
 * 関数としては「末尾に足す」: x ~ xs
 */
interface ISeq : Sequence<Any>, MultiArg {

    /** 要素を計算せずに分かる大きさ。分からなければ -1 */
    val knownSize: Int get() = -1

    /** 番号で直接引けるか（そうでなければ at は先頭から順に数える）*/
    val indexed: Boolean get() = false

    /** 要素がすべて計算済みの値か（関数を呼ばずに読める）*/
    val stored: Boolean get() = false

    /** 重なっている並びの段数 */
    val depth: Int get() = 0

    fun at(i: Int): Any {
        if (i >= 0) {
            var k = 0
            for (x in this) if (k++ == i) return x
            throw outOfRange(i, k)
        }
        throw outOfRange(i, -1)
    }

    /** 要素をすべて out の後に足す */
    fun fillTo(out: ArrayList<Any>) { for (x in this) out.add(x) }

    // ---- 足す・切り出す（どれも元の並びは変わらない）----

    fun appended(x: Any): ISeq = AppendSeq(settled(), arrayListOf(x), 1)
    fun prepended(x: Any): ISeq = PrependSeq(settled(), arrayListOf(x), 1)

    fun joined(o: ISeq): ISeq = when {
        o.knownSize == 0 -> this
        knownSize == 0 -> o
        else -> ConcatSeq.of(settled(), o.settled())
    }

    /** from から to の手前まで。to が負なら最後まで */
    fun slice(from: Int, to: Int): ISeq {
        val n = knownSize
        if (indexed && n >= 0) {
            val t = if (to < 0) n else minOf(to, n)
            return if (from == 0 && t == n) this else if (from >= t) CakeSeq.EMPTY else SubSeq(settled(), from, t)
        }
        return if (from == 0 && to < 0) this else if (to in 0..from) CakeSeq.EMPTY else RangeSeq(this, from, to)
    }

    // ---- 関数として ----

    override fun run(arg: Any): Any = appended(arg)
    override fun applyAll(args: List<Any>): Any = args.fold(this) { s, x -> s.appended(x) }

    companion object {
        const val MAX_DEPTH = 32
        fun outOfRange(i: Int, size: Int) =
            IndexOutOfBoundsException(if (size < 0) "Index $i out of bounds" else "Index $i out of bounds for length $size")
    }
}

/** 計算済みの値だけの並びが深く重なったら、1つのリストにまとめる（読み出しが遅くならないように）*/
fun ISeq.settled(): ISeq = if (stored && depth >= ISeq.MAX_DEPTH) CakeSeq(items()) else this

/** 要素のリスト（計算済みのリストならそのまま）*/
fun ISeq.items(): List<Any> {
    if (this is CakeSeq) return list
    return ArrayList<Any>(maxOf(knownSize, 10)).also { fillTo(it) }
}

/** 大きさ（分からなければ数える）*/
fun ISeq.length(): Int = knownSize.let { if (it >= 0) it else count() }

/** 値を Seq として見る。Seq でも配列・範囲・Java の List などでもなければ null */
fun seqOf(v: Any): ISeq? = when (v) {
    is ISeq -> v
    is CharSequence -> null
    is Collection<*> -> CakeSeq(v.map { it ?: Unit }) // あとで変わるかもしれないので写す
    is IntProgression -> IntRangeSeq(v)
    is Sequence<*> -> SourceSeq(v)
    else -> if (v.javaClass.isArray) CakeSeq(elementList(v)!!) else null
}

/** @Seq を実装したレコードのクラスが実装する interface。iterator が作る関数を、Maybe.Null を返すまで呼ぶ */
interface CakeRecordSeq : ISeq {
    override fun iterator(): Iterator<Any> {
        val step = invokeMember(this as CakeObject, "iterator") as? CakeFunction
            ?: throw RuntimeException("${type.label} の iterator は、次の値を返す関数を返す必要があります")
        return object : NextIterator() {
            override fun computeNext() {
                when (val v = step.run(Unit)) {
                    is org.crpth.cake.type.MaybeValue -> setNext(v.f0)
                    is org.crpth.cake.type.MaybeNull -> done()
                    else -> throw RuntimeException("${type.label} の iterator の関数は Maybe を返す必要があります（値: $v）")
                }
            }
        }
    }

    private fun invokeMember(o: CakeObject, name: String): Any {
        val f = o.type.traitMember(name)
        return (f as? CakeFunction ?: throw RuntimeException("関数ではありません: $f")).run(o)
    }
}

/** hasNext で次の値を先に計算する Iterator */
abstract class NextIterator : AbstractIterator<Any>()
