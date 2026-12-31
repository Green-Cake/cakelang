package org.crpth.cake.compile

import org.crpth.cake.type.boxed
import java.lang.classfile.CodeBuilder
import java.lang.classfile.TypeKind
import java.lang.constant.ClassDesc
import java.lang.constant.ConstantDescs
import java.lang.constant.ConstantDescs.CD_Object
import java.lang.constant.ConstantDescs.CD_String
import java.lang.constant.MethodTypeDesc

/**
 * コンパイル時に分かる値の型。prim のものは、箱に入れずに JVM のプリミティブで持つ。
 *   desc / boxDesc … JVM の型と、その箱の型
 */
internal enum class ST(val cakeName: String?, val clazz: Class<*>?, val rank: Int = -1) {
    INT("Int", Integer.TYPE, 0),
    LONG("Long", java.lang.Long.TYPE, 1),
    FLOAT("Float", java.lang.Float.TYPE, 2),
    DOUBLE("Double", java.lang.Double.TYPE, 3),
    SHORT("Short", java.lang.Short.TYPE, 0),
    BYTE("Byte", java.lang.Byte.TYPE, 0),
    CHAR("Char", Character.TYPE),
    BOOL("Bool", java.lang.Boolean.TYPE),
    STRING("String", null),
    ANY(null, null);

    val num get() = rank >= 0
    val prim get() = clazz != null
    val known get() = this != ANY

    val desc: ClassDesc get() = clazz?.let { ClassDesc.ofDescriptor(it.descriptorString()) } ?: CD_Object
    val boxDesc: ClassDesc get() = ClassDesc.of(clazz!!.boxed().name)
    /** ローカル変数と戻り値の命令の種類（Short / Byte / Char / Bool は int と同じ）*/
    val tk: TypeKind get() = when (this) {
        LONG -> TypeKind.LONG
        FLOAT -> TypeKind.FLOAT
        DOUBLE -> TypeKind.DOUBLE
        else -> if (prim) TypeKind.INT else TypeKind.REFERENCE
    }
    val width: Int get() = if (this == LONG || this == DOUBLE) 2 else 1

    companion object {
        private val ranked = listOf(INT, LONG, FLOAT, DOUBLE)

        /** 数どうしの計算の型（広い方。Byte と Short は Int）*/
        fun promote(a: ST, b: ST): ST = ranked[maxOf(a.rank, b.rank)]

        fun ofName(name: String): ST? = entries.firstOrNull { it.cakeName == name }
        fun classOfName(name: String): Class<*>? = ofName(name)?.takeIf { it.num }?.clazz
        fun ofClass(c: Class<*>): ST? = entries.firstOrNull { it.clazz == c }
        fun ofDesc(d: ClassDesc): ST? = entries.firstOrNull { it.prim && it.desc == d }

        /** 名前の並びから、レコードのフィールドなどの JVM の型 */
        fun descOfName(name: String): ClassDesc = ofName(name)?.let { if (it == STRING) CD_String else it.desc } ?: CD_Object
    }

    /** この型の値を to に広げられるか（同じ型を含む）*/
    fun widensTo(to: ST): Boolean = this == to || (prim && to.num && org.crpth.cake.type.canWiden(clazz!!, to.clazz!!))
}

/** スタックのプリミティブを箱に入れる */
internal fun CodeBuilder.boxPrim(k: ST) {
    if (k.prim) invokestatic(k.boxDesc, "valueOf", MethodTypeDesc.of(k.boxDesc, k.desc))
}

/** スタックの箱（その型と分かっているもの）を取り出す */
internal fun CodeBuilder.unboxExact(k: ST) {
    checkcast(k.boxDesc)
    invokevirtual(k.boxDesc, k.clazz!!.name + "Value", MethodTypeDesc.of(k.desc))
}

/** スタックのプリミティブを from から to に変換する（狭める変換は JVM の規則）*/
internal fun CodeBuilder.convertPrim(from: ST, to: ST) {
    if (from == to) return
    // まず to の計算の型（int / long / float / double）にする
    when (to.tk) {
        TypeKind.LONG -> when (from.tk) { TypeKind.INT -> i2l(); TypeKind.FLOAT -> f2l(); TypeKind.DOUBLE -> d2l(); else -> {} }
        TypeKind.FLOAT -> when (from.tk) { TypeKind.INT -> i2f(); TypeKind.LONG -> l2f(); TypeKind.DOUBLE -> d2f(); else -> {} }
        TypeKind.DOUBLE -> when (from.tk) { TypeKind.INT -> i2d(); TypeKind.LONG -> l2d(); TypeKind.FLOAT -> f2d(); else -> {} }
        else -> {
            when (from.tk) { TypeKind.LONG -> l2i(); TypeKind.FLOAT -> f2i(); TypeKind.DOUBLE -> d2i(); else -> {} }
            when (to) { ST.SHORT -> i2s(); ST.BYTE -> i2b(); ST.CHAR -> i2c(); else -> {} }
        }
    }
}

/** 0 を積む（変数の初期値）*/
internal fun CodeBuilder.zero(k: ST) {
    when (k.tk) {
        TypeKind.LONG -> lconst_0()
        TypeKind.FLOAT -> fconst_0()
        TypeKind.DOUBLE -> dconst_0()
        else -> iconst_0()
    }
}

private val CD_RT_ = ClassDesc.of(CakeRT::class.java.name)

/** スタックの (Object, 位置のノード) を、検査し、必要なら広げて k にする */
internal fun CodeBuilder.unboxChecked(k: ST) {
    val name = "unbox" + k.clazz!!.name.let { if (it == "boolean") "Bool" else it.replaceFirstChar(Char::uppercase) }
    invokestatic(CD_RT_, name, MethodTypeDesc.of(k.desc, CD_Object, CD_Object))
}

/** スタックの Object を、Java の引数の型 t にする。node は位置のノードを積む */
internal fun CodeBuilder.toJavaParam(t: Class<*>, node: (CodeBuilder) -> Unit) {
    val k = ST.ofClass(t)
    when {
        k == ST.FLOAT -> { node(this); invokestatic(CD_RT_, "floatArg", MethodTypeDesc.of(k.desc, CD_Object, CD_Object)) } // Double も受け取る
        k != null -> { node(this); unboxChecked(k) }
        t == Any::class.java -> {}
        org.crpth.cake.type.isNumeric(t) || org.crpth.cake.JavaFunctions.method(t) != null -> {
            loadConstant(ClassDesc.of(t.name))
            node(this)
            invokestatic(CD_RT_, "boxedArg", MethodTypeDesc.of(CD_Object, CD_Object, ConstantDescs.CD_Class, CD_Object))
            checkcast(ClassDesc.of(t.name))
        }
        else -> checkcast(ClassDesc.ofDescriptor(t.descriptorString()))
    }
}
