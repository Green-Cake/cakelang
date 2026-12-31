package org.crpth.cake

import java.util.stream.BaseStream

/** for / map / collect などで順に取り出せる値なら、その要素の並び（Java の配列も含む）。でなければ null */
fun elementsOf(v: Any): Sequence<Any?>? = when (v) {
    is CharSequence -> v.asSequence()
    is Sequence<*> -> v
    is Iterable<*> -> Sequence { v.iterator() }
    is Iterator<*> -> Sequence { v }
    is BaseStream<*, *> -> Sequence { v.iterator() }
    is Array<*> -> v.asSequence()
    is IntArray -> v.asSequence()
    is LongArray -> v.asSequence()
    is DoubleArray -> v.asSequence()
    is FloatArray -> v.asSequence()
    is ByteArray -> v.asSequence()
    is ShortArray -> v.asSequence()
    is CharArray -> v.asSequence()
    is BooleanArray -> v.asSequence()
    else -> null
}

/** 要素のリスト（Java の null は unit にする）*/
fun elementList(v: Any): List<Any>? = elementsOf(v)?.map { it ?: Unit }?.toList()

/** x ~ seq（引数が 1 つ）: Java のコレクション（List や Set）なら中身を並べる。ほかの値は、それ 1 つの Seq */
fun seqOfOne(x: Any): Any = CakeSeq(if (x is Collection<*>) elementList(x)!! else listOf(x))

/** Seq の関数（$map、$size など）を使える Java の型: 配列、a..b の範囲、#(…) や map の結果のような遅延の並び */
fun isSeqLike(c: Class<*>): Boolean = c.isArray || IntProgression::class.java.isAssignableFrom(c) || Sequence::class.java.isAssignableFrom(c)
