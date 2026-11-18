package org.crpth.cake

import org.crpth.cake.type.CakeTypeObject

open class CakeObject(open val typeGetter: ()-> CakeTypeObject, val values: List<Any>) {

    constructor(type: CakeTypeObject, values: List<Any>): this({ type }, values)

    val type get() = typeGetter()

    override fun toString() =
        (type.name ?: "") + type.fields.indices.joinToString(", ", "(", ")") {
            "${type.fields[it].name}=${values[it]}"
        }
}