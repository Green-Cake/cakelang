package org.crpth.cake

import kotlin.getValue
import kotlin.lazy

class CakeDictionary(val seq: Sequence<*>) : Map<Any, Any> {

    val map: Map<Any, Any> by lazy { seq.chunked(2) { it[0]!! to it[1]!! }.toMap() }

    override val size by map::size

    override val keys by map::keys

    override val values by map::values

    override val entries by map::entries

    override fun isEmpty() = map.isEmpty()

    override fun containsKey(key: Any) = map.containsKey(key)

    override fun containsValue(value: Any) = map.containsValue(value)

    override fun get(key: Any) = map[key]

}