package org.crpth.cake

import org.crpth.cake.type.CakeTypeObject

/**
 * レコードの値。ふつうは CakeRecord を継承した生成クラスの値だが、
 * Java のクラスを継承した型（let P: [a@Int] <- javax.swing.JPanel[]）では、その Java のクラスのサブクラスになる
 */
interface CakeObject {
    val type: CakeTypeObject

    /** i 番目のフィールド（type.fields の順。継承したフィールドも含む）*/
    fun cakeField(i: Int): Any
}

/** フィールドの値（読み取り専用のビュー）*/
val CakeObject.values: List<Any>
    get() = object : AbstractList<Any>() {
        override val size: Int get() = type.fields.size
        override fun get(index: Int): Any = cakeField(index)
    }

fun CakeObject.describe(): String =
    org.crpth.cake.node.Operators.show(this) ?: if (type.fields.isEmpty() && type.enumOf != null) type.name ?: "" // enum のフィールドのないバリアント
    else (type.name ?: "") + type.fields.indices.joinToString(", ", "(", ")") { "${type.fields[it].name}=${cakeField(it)}" }

/** 定義のノードを持たない型の値 */
class PlainObject(override val type: CakeTypeObject, private val fieldValues: List<Any>) : CakeObject {
    override fun cakeField(i: Int): Any = fieldValues[i]
    override fun toString() = describe()
}
