package org.crpth.cake.type

import org.crpth.cake.CakeField
import org.crpth.cake.CakeRuntime

@JvmInline
value class JavaSimpleType (override val clazz: Class<*>) : CakeType {

    override val name: String get() = label

    override val fields: List<CakeField> get() = emptyList()

    override fun hasField(fieldName: String) = false
    override fun getter(fieldName: String) = throw RuntimeException()

    override val label: String
        get() = clazz.name

    override fun coerce(v: Any): Any? = try {
        clazz.cast(v)
    } catch (_: ClassCastException) {
        null
    }

    override fun namespace(runtime: CakeRuntime) = runtime.classNamespace(clazz)

}