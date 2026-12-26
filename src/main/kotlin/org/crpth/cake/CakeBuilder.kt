package org.crpth.cake

/**
 * 変更できる並び。Seq を1つずつ足して作るとき、毎回コピーしないために使う。
 *
 *   let b: unit ~ Builder       空の Builder（xs ~ Builder なら xs の要素から始める）
 *   x ~ b$add                   末尾に足す（b を返す）
 *   b$build                     今の中身の Seq（あとで b を変えても変わらない）
 *
 * Cake からは Java のクラスとして見えるので、メソッドは静的に解決されて直接呼ばれる。
 */
class CakeBuilder(init: Any) : Iterable<Any> {

    private val list = ArrayList<Any>()

    init { if (init != Unit) addAll(init) }

    fun add(x: Any): CakeBuilder { list.add(x); return this }
    fun addAll(xs: Any): CakeBuilder { elementsOf(xs)?.forEach { list.add(it ?: Unit) } ?: throw RuntimeException("$xs is not iterable!"); return this }
    fun insert(i: Int, x: Any): CakeBuilder { list.add(at(i, list.size), x); return this }
    fun set(i: Int, x: Any): CakeBuilder { list[at(i, list.size - 1)] = x; return this }
    fun get(i: Int): Any = list[at(i, list.size - 1)]
    fun removeAt(i: Int): CakeBuilder { list.removeAt(at(i, list.size - 1)); return this }
    fun clear(): CakeBuilder { list.clear(); return this }
    fun size(): Int = list.size
    fun isEmpty(): Boolean = list.isEmpty()
    fun build(): CakeSeq = CakeSeq(ArrayList(list))

    override fun iterator(): Iterator<Any> = list.iterator()
    override fun toString() = "Builder$list"

    private fun at(i: Int, max: Int): Int =
        if (i in 0..max) i else throw RuntimeException("Builder の番号が範囲外です: $i（大きさ ${list.size}）")
}
