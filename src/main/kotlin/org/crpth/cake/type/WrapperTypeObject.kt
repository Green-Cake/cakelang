package org.crpth.cake.type

import org.crpth.cake.CakeField
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.CakeRuntime
import org.crpth.cake.func
import java.lang.reflect.Constructor
import java.lang.reflect.InvocationTargetException

/**
 * @param paramTypes if null, it means this class can't use for initializing.
 */
class WrapperTypeObject internal constructor(override val clazz: Class<*>, val paramTypes: List<CakeType>) : CakeType, CakeFunction {

    override var name: String? = null

    override fun hasField(fieldName: String) = false

    val simpleType = JavaSimpleType(clazz)

    override val fields: List<CakeField>
        get() = paramTypes.mapIndexed { i, p -> CakeField("f$i", p) }

    private val constructor: Constructor<*>? = findConstructor()

    override val label: String by simpleType::label

    override fun coerce(v: Any): Any? = simpleType.coerce(v)

    override fun namespace(runtime: CakeRuntime) = simpleType.namespace(runtime)

    private fun findConstructor(): Constructor<*>? {

        val wanted = paramTypes.map { it.clazz.boxed() }
        return clazz.constructors.firstOrNull { c ->
            val ps = c.parameterTypes
            ps.size == wanted.size && ps.indices.all { ps[it].boxed().isAssignableFrom(wanted[it]) }
        }

    }

    override fun run(arg: Any): Any = collect(emptyList(), arg)

    private fun collect(got: List<Any>, arg: Any): Any {

        if (paramTypes.isEmpty()) return instantiate(emptyList())
        val pt = paramTypes[got.size]
        val v = pt.coerce(arg) ?: toJavaArg(arg, pt.clazz) ?: throw RuntimeException(
            "型が合いません: $label の ${got.size + 1}番目の引数は ${pt.label} ですが ${clazz.name} が渡されました（値: $arg）"
        )
        val next = got.plus(listOf(v))
        if (next.size == paramTypes.size) return instantiate(next)
        return object : CakeFunction {
            override fun run(arg: Any): Any = collect(next, arg)
        }
    }

    private fun instantiate(args: List<Any>): Any = try {
        val r = constructor?.newInstance(*args.toTypedArray()) ?: throw ReflectiveOperationException()
        if (org.crpth.cake.JavaArgs.throwing(constructor!!)) BuiltinResult.value(r) else r
    } catch (e: InvocationTargetException) {
        if (org.crpth.cake.JavaArgs.throwing(constructor!!)) BuiltinResult.failure(e.targetException)
        else throw org.crpth.cake.JavaThrown("$label のコンストラクタが例外を投げました: ${e.targetException}", e.targetException)
    } catch (e: ReflectiveOperationException) {
        throw RuntimeException("$label を$args で生成できません: $e")
    }

    override fun getter(fieldName: String): CakeFunction = func { arg ->

        val obj = clazz.cast(arg) ?: throw RuntimeException()

        try {
            obj::class.java.getField(fieldName)
        } catch (_: Throwable) {
            obj::class.members.firstOrNull { it.name == fieldName && it.parameters.size == 1 }?.call(obj)!!
        }

    }

    override fun toString() = "WrapperTypeObject(class=$clazz, params=$paramTypes)"

    override fun assignableFrom(type: CakeType) = (type is JavaSimpleType && clazz.isAssignableFrom(type.clazz)) || (type is WrapperTypeObject && clazz.isAssignableFrom(type.clazz))

}

