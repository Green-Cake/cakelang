package org.crpth.cake

import org.crpth.cake.func.CakeFunction
import org.crpth.cake.type.JavaSimpleType

fun <T> Sequence<T>.hasDuplicate(): Boolean {
    val seen = HashSet<T>()
    for (item in this) {
        if (!seen.add(item)) return true
    }
    return false
}

inline fun func(crossinline block: (arg: Any)->Any) = object : CakeFunction {
    override fun run(arg: Any) = block(arg)
}

fun Any.runF(arg: Any) = (this as CakeFunction).run(arg)

inline fun <reified T> wrapClass(clazz: Class<*> = T::class.java) = JavaSimpleType(clazz)
