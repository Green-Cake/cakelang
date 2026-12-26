package org.crpth.cake.type

import org.crpth.cake.CakeField
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.NamespaceOwner

interface CakeType : NamespaceOwner {

    companion object {

        fun wrap(clazz: Class<*>, paramTypes: List<CakeType>?=null): CakeType {
            return if(paramTypes == null)
                JavaSimpleType(clazz)
            else
                WrapperTypeObject(clazz, paramTypes)
        }

    }

    val clazz: Class<*>
    val label: String          // エラーメッセージ用の表示名
    fun coerce(v: Any): Any?   // 受け入れるなら（必要なら変換して）値を返し、合わなければ null

    fun assignableFrom(type: CakeType): Boolean

    val name: String?
    val fields: List<CakeField>

    fun hasField(fieldName: String): Boolean
    fun getter(fieldName: String): CakeFunction

}

