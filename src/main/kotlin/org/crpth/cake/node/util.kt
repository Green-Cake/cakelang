package org.crpth.cake.node

import org.crpth.cake.LazySeq
import org.crpth.cake.seqOf
import org.crpth.cake.type.CakeType

// ============================================================
// 数の演算（インタプリタと、型が分からないときのコンパイル版で共通）
//
// 型が違うときは広い方にそろえる: Int < Long < Float < Double
// Byte と Short は Int として計算する（JVM と同じ）。
// Char は、Char ± 数 = Char、Char - Char = Int
// ============================================================

/** 計算に使う型の広さ */
private fun rank(n: Number): Int = when (n) {
    is Int, is Short, is Byte -> 0
    is Long -> 1
    is Float -> 2
    else -> 3 // Double と、そのほかの Number（BigDecimal など）
}

private inline fun arith(
    a: Number, b: Number,
    i: (Int, Int) -> Int, l: (Long, Long) -> Long, f: (Float, Float) -> Float, d: (Double, Double) -> Double,
): Number = when (maxOf(rank(a), rank(b))) {
    0 -> i(a.toInt(), b.toInt())
    1 -> l(a.toLong(), b.toLong())
    2 -> f(a.toFloat(), b.toFloat())
    else -> d(a.toDouble(), b.toDouble())
}

fun Number.plus(n: Number): Number = arith(this, n, { a, b -> a + b }, { a, b -> a + b }, { a, b -> a + b }, { a, b -> a + b })
fun Number.minus(n: Number): Number = arith(this, n, { a, b -> a - b }, { a, b -> a - b }, { a, b -> a - b }, { a, b -> a - b })
fun Number.times(n: Number): Number = arith(this, n, { a, b -> a * b }, { a, b -> a * b }, { a, b -> a * b }, { a, b -> a * b })
fun Number.div(n: Number): Number = arith(this, n, { a, b -> a / b }, { a, b -> a / b }, { a, b -> a / b }, { a, b -> a / b })
fun Number.mod(n: Number): Number = arith(this, n, { a, b -> a % b }, { a, b -> a % b }, { a, b -> a % b }, { a, b -> a % b })

/** Char の足し算と引き算。Char の計算でなければ null */
fun charPlus(l: Any, r: Any): Any? = when {
    l is Char && r is Number && rank(r) == 0 -> l + r.toInt()
    r is Char && l is Number && rank(l) == 0 -> r + l.toInt()
    else -> null
}

fun charMinus(l: Any, r: Any): Any? = when {
    l is Char && r is Char -> l - r
    l is Char && r is Number && rank(r) == 0 -> l - r.toInt()
    else -> null
}

fun typeName(t: Any): String = when (t) {
    is CakeType -> t.label
    else -> "?"
}

fun cakeEquals(l: Any, r: Any): Boolean =
    when {
        l is Number && r is Number -> when (maxOf(rank(l), rank(r))) {
            0 -> l.toInt() == r.toInt()
            1 -> l.toLong() == r.toLong()
            2 -> l.toFloat() == r.toFloat()
            else -> l.toDouble() == r.toDouble()
        }
        l is Char && r is String -> l.toString() == r
        l is String && r is Char -> l == r.toString()
        else -> objectEquals(l, r)
    }

/** 数と文字のほか。cakeEquals を小さく保つ（JIT が呼び出し元に展開できるように）ため、分けている */
private fun objectEquals(l: Any, r: Any): Boolean =
    // 1..3 と #(1, 2, 3) も、中身を比べる
    if (l is IntProgression && r is LazySeq || l is LazySeq && r is IntProgression) seqOf(l)!! == seqOf(r)!!
    else Operators.equal(l, r) ?: (l == r)

fun cakeCompare(l: Any, r: Any): Int = when {
    l is Number && r is Number -> when (maxOf(rank(l), rank(r))) {
        0 -> l.toInt().compareTo(r.toInt())
        1 -> l.toLong().compareTo(r.toLong())
        2 -> l.toFloat().compareTo(r.toFloat())
        else -> l.toDouble().compareTo(r.toDouble())
    }
    l is String && r is String -> l.compareTo(r)
    l is Char && r is Char -> l.compareTo(r)
    l is Char && r is String -> l.toString().compareTo(r)
    l is String && r is Char -> l.compareTo(r.toString())
    else -> Operators.compare(l, r) ?: throw RuntimeException(
        "大小を比べられない値です: $l と $r" + if (l is org.crpth.cake.CakeObject) "（自分の型を比べるには @Ord { impl let compare: … } を実装します）" else ""
    )
}

// ---------- 型の変換（toInt などの組み込みと、広げる変換）----------

/** v を number の型 to に変換する（toInt、toLong など。小数は切り捨て、範囲を越えた分は JVM の規則）*/
fun convertNumber(v: Any, to: Class<*>, name: String): Any {
    val n: Number = when (v) {
        is Number -> v
        is Char -> v.code
        else -> throw RuntimeException("$name に使えるのは数か Char です: $v")
    }
    return when (to) {
        Int::class.javaObjectType -> n.toInt()
        Long::class.javaObjectType -> n.toLong()
        Float::class.javaObjectType -> n.toFloat()
        Double::class.javaObjectType -> n.toDouble()
        Short::class.javaObjectType -> n.toInt().toShort()
        Byte::class.javaObjectType -> n.toInt().toByte()
        Char::class.javaObjectType -> n.toInt().toChar()
        else -> error("数の型ではありません: $to")
    }
}

/** 四捨五入して Int に（0.5 は大きい方へ。java.lang.Math.round と同じ）*/
fun roundToInt(v: Any): Int = when (v) {
    is Int -> v
    is Float -> Math.round(v)
    is Number -> if (rank(v) <= 1) v.toInt() else Math.round(v.toDouble()).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    else -> throw RuntimeException("round に使えるのは数です: $v")
}
