package org.crpth.cake

import org.crpth.cake.type.SeqTrait

/** はじめから値をリストで持つ Seq */
class CakeSeq(val list: List<Any>) : LazySeq() {

    companion object {

        val EMPTY = CakeSeq(emptyList())

        /** Cake の組み込みの trait Seq */
        lateinit var Type: SeqTrait

        /** ランタイムがもう作られているか（Seq と Maybe は、プロセスに1つだけ）*/
        val ready: Boolean get() = ::Type.isInitialized

    }

    override val knownSize get() = list.size
    override val indexed get() = true
    override val stored get() = true
    override fun at(i: Int): Any = list[i]
    override fun iterator(): Iterator<Any> = list.iterator()
    override fun fillTo(out: ArrayList<Any>) { out.addAll(list) }

    override fun appended(x: Any): ISeq = if (list.isEmpty()) CakeSeq(listOf(x)) else super.appended(x)
    override fun prepended(x: Any): ISeq = if (list.isEmpty()) CakeSeq(listOf(x)) else super.prepended(x)
    override fun applyAll(args: List<Any>): Any = if (list.isEmpty()) CakeSeq(args.toList()) else super.applyAll(args) // (1, 2, 3) ~ seq

    override fun toString() = list.toString()
}
