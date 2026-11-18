package org.crpth.cake.node

import org.crpth.cake.type.CakeType

fun Number.plus(n: Number): Number {

    if(this is Double || n is Double)
        return this.toDouble() + n.toDouble()

    return this.toInt() + n.toInt()

}
fun Number.minus(n: Number): Number {

    if(this is Double || n is Double)
        return this.toDouble() - n.toDouble()

    return this.toInt() - n.toInt()

}
fun Number.times(n: Number): Number {

    if(this is Double || n is Double)
        return this.toDouble() * n.toDouble()

    return this.toInt() * n.toInt()

}
fun Number.div(n: Number): Number {

    if(this is Double || n is Double)
        return this.toDouble() / n.toDouble()

    return this.toInt() / n.toInt()

}

fun Number.mod(n: Number): Number {

    if(this is Double || n is Double)
        return this.toDouble() % n.toDouble()

    return this.toInt() % n.toInt()

}

fun typeName(t: Any): String = when (t) {
    is CakeType -> t.label
    else -> "?"
}

fun cakeEquals(l: Any, r: Any): Boolean =
    if (l is Number && r is Number) {
        if (l is Double || r is Double) l.toDouble() == r.toDouble()
        else l.toInt() == r.toInt()
    } else {
        l == r
    }

fun cakeCompare(l: Any, r: Any): Int = when {
    l is Number && r is Number ->
        if (l is Double || r is Double) l.toDouble().compareTo(r.toDouble())
        else l.toInt().compareTo(r.toInt())
    l is String && r is String -> l.compareTo(r)
    else -> throw RuntimeException(
        "比較できない型です"
    )
}

