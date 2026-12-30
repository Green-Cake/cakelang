package org.crpth.cake.type

import org.crpth.cake.CakeField
import org.crpth.cake.CakeRuntime
import org.crpth.cake.JavaConstructors
import org.crpth.cake.MultiArg

@JvmInline
value class JavaSimpleType (override val clazz: Class<*>) : CakeType, MultiArg {

    override val name: String get() = label

    // 値を渡すと、引数に合うコンストラクタで値を作る
    override fun run(arg: Any): Any = JavaConstructors.run(clazz, emptyList(), arg)
    override fun applyAll(args: List<Any>): Any = JavaConstructors.applyAll(clazz, args)

    override val fields: List<CakeField> get() = emptyList()

    override fun hasField(fieldName: String) = false
    override fun getter(fieldName: String) = throw RuntimeException()

    override val label: String
        get() = clazz.name

    /** 数の型は、狭い型の値を広げて受け取る（Double の場所の Int など）*/
    override fun coerce(v: Any): Any? {
        val c = clazz.boxed()
        return if (c.isInstance(v)) v else widen(v, c)
    }

    /** 変換なしで、この型の値か */
    fun isInstance(v: Any): Boolean = clazz.boxed().isInstance(v)

    override fun namespace(runtime: CakeRuntime) = runtime.classNamespace(clazz)

    // _（Any）は、レコードや Seq も含めて何でも受け取る
    override fun assignableFrom(type: CakeType) = clazz == Any::class.java ||
        (type is JavaSimpleType && clazz.isAssignableFrom(type.clazz)) || (type is WrapperTypeObject && clazz.isAssignableFrom(type.clazz)) ||
        (type is CakeTypeObject && type.javaSupers().any { clazz.isAssignableFrom(it) })

}