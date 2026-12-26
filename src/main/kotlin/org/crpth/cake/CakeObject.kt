package org.crpth.cake

import org.crpth.cake.type.CakeTypeObject

open class CakeObject(open val typeGetter: ()-> CakeTypeObject, open val values: List<Any>) {

    constructor(type: CakeTypeObject, values: List<Any>): this({ type }, values)

    val type get() = typeGetter()

    override fun toString() =
        if (type.fields.isEmpty() && type.enumOf != null) type.name ?: "" // enum のフィールドのないバリアント
        else (type.name ?: "") + type.fields.indices.joinToString(", ", "(", ")") {
            "${type.fields[it].name}=${values[it]}"
        }
}