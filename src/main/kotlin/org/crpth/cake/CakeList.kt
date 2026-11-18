package org.crpth.cake

import org.crpth.cake.type.CakeTypeObject

/**
 * @see org.crpth.cake.type.CakeType
 */
class CakeList(val list: List<Any>) : CakeObject({ Type }, list), CakeFunction, Iterable<Any> {

    companion object {

        val EMPTY = CakeList(emptyList())

        lateinit var Type: CakeTypeObject

    }

    override fun run(arg: Any) = CakeList(list + arg)

    override fun toString() = list.toString()

    fun get(index: Int) = list[index]

    override fun iterator(): Iterator<Any> = list.iterator()

    fun size(): Int = list.size
    fun take(n: Int): CakeList = CakeList(list.take(n))
    fun drop(n: Int): CakeList = CakeList(list.drop(n))
    fun append(x: Any): CakeList = CakeList(list + listOf(x))
    fun concat(other: CakeList): CakeList = CakeList(list + other.list)

}