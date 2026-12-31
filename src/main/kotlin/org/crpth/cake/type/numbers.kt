package org.crpth.cake.type

// ============================================================
// 数の型の、情報を失わない（広げる）変換
//   Byte → Short → Int → Long → Float → Double、Char → Int → …（Java と同じ）
// 行う場所: 宣言・代入・レコードのフィールド・Java のメソッドの引数
// ============================================================

private val order: Map<Class<*>, Int> = mapOf(
    Byte::class.javaObjectType to 0, Short::class.javaObjectType to 1, Int::class.javaObjectType to 2,
    Long::class.javaObjectType to 3, Float::class.javaObjectType to 4, Double::class.javaObjectType to 5,
)
private val charType: Class<*> = Char::class.javaObjectType

fun isNumeric(c: Class<*>): Boolean = c.boxed() in order

/** 型 from の値を、型 to に広げられるか（同じ型は含まない）。どちらも箱でもプリミティブでもよい */
fun canWiden(from: Class<*>, to: Class<*>): Boolean {
    val f = from.boxed()
    val t = order[to.boxed()] ?: return false
    if (f == charType) return t >= 2
    val fo = order[f] ?: return false
    return fo < t
}

/** v を数の型 to に広げた値。広げられなければ null */
fun widen(v: Any, to: Class<*>): Any? {
    if (!canWiden(v.javaClass, to)) return null
    val n: Number = if (v is Char) v.code else v as Number
    return when (to.boxed()) {
        Short::class.javaObjectType -> n.toShort()
        Int::class.javaObjectType -> n.toInt()
        Long::class.javaObjectType -> n.toLong()
        Float::class.javaObjectType -> n.toFloat()
        else -> n.toDouble()
    }
}

/** Java のメソッドの引数に渡す値にする。広げる変換に加えて、Double を Float にもできる。渡せなければ null */
fun toJavaArg(v: Any, to: Class<*>): Any? = when {
    to.boxed().isInstance(v) -> v
    v is Double && to.boxed() == Float::class.javaObjectType -> v.toFloat()
    to.isInterface -> org.crpth.cake.JavaFunctions.convert(v, to) // 関数 → Runnable など
    else -> widen(v, to)
}
