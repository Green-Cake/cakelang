package org.crpth.cake

import org.crpth.cake.func.CakeFunction
import org.crpth.cake.node.ReturnSignal
import org.crpth.cake.type.BuiltinResult
import org.crpth.cake.type.boxed
import org.crpth.cake.type.toJavaArg
import java.lang.reflect.Constructor
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Modifier

/**
 * <型> を書かない Java のコンストラクタ: (2, 1, 1) ~ java.awt.BasicStroke
 *   まとめて渡した引数の数と型から、メソッドと同じ規則（JavaArgs）で選ぶ。
 *   引数なしのコンストラクタは unit を渡して呼ぶ。引数が足りなければ、続きを待つ関数を返す。
 * 型を決めておきたいときは、これまでどおり java.awt.BasicStroke<Float, Int, Int> と書く。
 */
object JavaConstructors {

    // 組み込みの型（Int、String など）は、コンストラクタとして使わない（変換は toInt や str）
    private val builtin: Set<Class<*>> = setOf(
        Any::class.java, String::class.java, Unit::class.java, Void::class.java, CakeFunction::class.java,
        Int::class.javaObjectType, Double::class.javaObjectType, Boolean::class.javaObjectType, Long::class.javaObjectType,
        Float::class.javaObjectType, Short::class.javaObjectType, Byte::class.javaObjectType, Char::class.javaObjectType,
    )

    /** 値を作れるクラスの、public なコンストラクタ */
    fun of(c: Class<*>): List<Constructor<*>> =
        if (c.boxed() in builtin || Modifier.isAbstract(c.modifiers) || c.isArray) emptyList() else c.constructors.toList()

    fun applyAll(c: Class<*>, args: List<Any>): Any {
        if (args.size > 1) pick(c, args)?.let { return create(c, it, args) }
        var cur: Any = run(c, emptyList(), args[0])
        for (a in args.drop(1)) cur = (cur as? CakeFunction ?: throw noMatch(c, args)).run(a)
        return cur
    }

    fun run(c: Class<*>, prev: List<Any>, arg: Any): Any {
        val all = of(c)
        if (all.isEmpty()) throw RuntimeException("${c.simpleName} は、呼び出して値を作れない型です")
        val got = prev + arg
        if (got.size == 1 && arg === Unit) all.firstOrNull { it.parameterCount == 0 }?.let { return create(c, it, emptyList()) }
        pick(c, got)?.let { return create(c, it, got) }
        if (all.none { it.parameterCount > got.size && fits(it, got, JavaArgs.levels.last) }) throw noMatch(c, got)
        return object : CakeFunction {
            override fun run(arg: Any): Any = run(c, got, arg)
        }
    }

    private fun noMatch(c: Class<*>, args: List<Any>) = RuntimeException(
        "${c.simpleName} に合うコンストラクタがありません（引数: ${args.joinToString(", ") { CakeRuntime.typeOf(it).label }}）"
    )

    private fun fits(k: Constructor<*>, args: List<Any>, level: Int) =
        args.indices.all { JavaArgs.accepts(k.parameterTypes[it], args[it].javaClass, level) }

    private fun pick(c: Class<*>, args: List<Any>): Constructor<*>? {
        val ks = of(c).filter { it.parameterCount == args.size }
        fun specific(a: Constructor<*>, b: Constructor<*>) = JavaArgs.moreSpecific(a.parameterTypes, b.parameterTypes)
        for (level in JavaArgs.levels) {
            ks.filter { fits(it, args, level) }
                .reduceOrNull { a, b -> if (specific(b, a) && !specific(a, b)) b else a }?.let { return it }
        }
        return null
    }

    private fun create(c: Class<*>, k: Constructor<*>, args: List<Any>): Any = try {
        val ps = k.parameterTypes
        val r = k.newInstance(*Array(args.size) { toJavaArg(args[it], ps[it]) })
        if (JavaArgs.throwing(k)) BuiltinResult.value(r) else r
    } catch (e: InvocationTargetException) {
        val t = e.targetException
        if (JavaArgs.throwing(k)) BuiltinResult.failure(t)
        else if (t is CakeError || t is ReturnSignal) throw t
        else throw JavaThrown("${c.name} のコンストラクタが例外を投げました: $t", t)
    } catch (e: ReflectiveOperationException) {
        throw RuntimeException("${c.simpleName} を作れません: $e")
    }
}
