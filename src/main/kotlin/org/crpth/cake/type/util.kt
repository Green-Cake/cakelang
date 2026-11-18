package org.crpth.cake.type

private val boxedOf = HashMap<Class<*>, Class<*>>().apply {
    for (k in listOf(Int::class, Long::class, Double::class, Float::class,
        Boolean::class, Char::class, Short::class, Byte::class)) {
        put(k.javaPrimitiveType!!, k.javaObjectType)
    }
}

fun Class<*>.boxed(): Class<*> = boxedOf[this] ?: this