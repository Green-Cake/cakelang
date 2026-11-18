package org.crpth.cake.type

import org.crpth.cake.CakeField
import org.crpth.cake.CakeFunction
import org.crpth.cake.CakeNamespace
import org.crpth.cake.CakeObject
import org.crpth.cake.CakeRuntime
import org.crpth.cake.Scope

open class CakeTypeObject(override val fields: List<CakeField>, declScope: Scope) :
    CakeType, CakeFunction {

    override val clazz: Class<*> get() = this::class.java

    override var name: String? = null

    protected val ns = CakeNamespace({ name ?: "<anonymous>" }, declScope, self = this).also { ns ->
        ns.validate = { names ->
            names.firstOrNull { hasField(it) }?.let {
                throw RuntimeException("$label: namespace のメンバー '$it' がフィールド名と重複しています")
            }
        }
    }

    override fun namespace(runtime: CakeRuntime) = ns

    override fun hasField(fieldName: String) = fields.any { it.name == fieldName }

    override val label: String
        get() = name ?: fields.joinToString(", ", "[", "]") { "${it.name}@${it.type.label}" }

    override fun coerce(v: Any): Any? = if (v is CakeObject && v.type === this) v else null

    override fun run(arg: Any): Any = collect(emptyList(), arg)

    private fun collect(got: List<Any>, arg: Any): Any {
        val field = fields[got.size]
        val v = field.type.coerce(arg) ?: throw RuntimeException(
            "型が合いません: $label.${field.name} は ${field.type.label} です"
        )
        val next = got.plus(listOf(v))
        if (next.size == fields.size) return CakeObject(this, next)
        return object : CakeFunction {
            override fun run(arg: Any): Any = collect(next, arg)
        }
    }

    override fun getter(fieldName: String): CakeFunction {
        val index = fields.indexOfFirst { it.name == fieldName }
        if (index < 0) throw RuntimeException("$label にフィールド '$fieldName' はありません")
        return object : CakeFunction {
            override fun run(arg: Any): Any {
                val o = arg as? CakeObject
                if (o == null || o.type !== this@CakeTypeObject) throw RuntimeException(
                    "$label.$fieldName には $label のオブジェクトが必要です" +
                            "（渡された値: ${arg}）"
                )
                return o.values[index]
            }
        }
    }

}