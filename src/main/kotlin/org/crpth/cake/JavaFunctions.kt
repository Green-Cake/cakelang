package org.crpth.cake

import org.crpth.cake.func.CakeFunction
import org.crpth.cake.type.toJavaArg
import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandleProxies
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/**
 * Cake の関数を、Java の関数型 interface（Runnable、Comparator など）の値にする。
 *
 *   { "run" ~ outln } ~ java.lang.Thread           … Java のメソッドとコンストラクタの引数では、自動で変わる
 *   { a, b | a$length - b$length } ~ Comparator    … その interface の値を作る
 *
 * 引数は1つずつ渡す（引数のないメソッドなら unit）。null は unit にして渡し、戻り値の unit は null にする。
 */
object JavaFunctions {

    private val methods = ConcurrentHashMap<Class<*>, Optional<Method>>()

    /** 関数型 interface なら、ただ1つの抽象メソッド */
    fun method(c: Class<*>): Method? = methods.getOrPut(c) { Optional.ofNullable(find(c)) }.orElse(null)

    private fun find(c: Class<*>): Method? {
        if (!c.isInterface || c.isAnnotation || c.isSealed || !Modifier.isPublic(c.modifiers) || !c.module.isExported(c.packageName)) return null
        if (CakeFunction::class.java.isAssignableFrom(c)) return null
        val objects = Any::class.java.methods.map(JavaInherit::key).toSet()
        val left = c.methods.filter { Modifier.isAbstract(it.modifiers) && JavaInherit.key(it) !in objects }
        if (left.isEmpty() || left.any { it.name != left[0].name || it.parameterCount != left[0].parameterCount }) return null
        // 親の interface のメソッドを、型を狭めて宣言し直していれば、狭いほう
        return left.firstOrNull { a -> left.all { b -> b.returnType.isAssignableFrom(a.returnType) && JavaArgs.moreSpecific(a.parameterTypes, b.parameterTypes) } }
    }

    /** 関数として渡せる値のクラスか（Seq も関数として呼べるが、ここでは関数とみなさない）*/
    private fun isFunction(c: Class<*>) = CakeFunction::class.java.isAssignableFrom(c) && !ISeq::class.java.isAssignableFrom(c)

    /** クラス from の値を、関数型 interface の to にできるか */
    fun accepts(to: Class<*>, from: Class<*>): Boolean = isFunction(from) && method(to) != null

    /** v をそのまま渡せず、interface の値に変えれば渡せるか */
    fun convertsOnly(v: Any, to: Class<*>) = !to.isInstance(v) && accepts(to, v.javaClass)

    /** どちらも関数型 interface で引数の数が同じなら、値を返すほうを選ぶ（submit の Callable と Runnable など）*/
    fun prefers(a: Class<*>, b: Class<*>): Boolean {
        val x = method(a) ?: return false
        val y = method(b) ?: return false
        return x.parameterCount == y.parameterCount && x.returnType != Void.TYPE && y.returnType == Void.TYPE
    }

    /** v が関数で、to が関数型 interface なら、その値にする。そうでなければ null */
    fun convert(v: Any, to: Class<*>): Any? = if (v is CakeFunction && accepts(to, v.javaClass)) wrap(v, to, method(to)!!) else null

    private fun wrap(f: CakeFunction, to: Class<*>, m: Method): Any = if (handles) byHandle(f, to, m) else byProxy(f, to, m)

    /** MethodHandleProxies が使えるか（Playground のブラウザー用の JVM では使えない）*/
    private val handles: Boolean by lazy {
        try {
            val c = Comparator::class.java
            (byHandle(object : CakeFunction { override fun run(arg: Any): Any = this }, c, method(c)!!) as Comparator<*>).reversed() != null
        } catch (_: Exception) { false } catch (_: LinkageError) { false }
    }

    private val CALL: MethodHandle by lazy {
        MethodHandles.lookup().findStatic(
            JavaFunctions::class.java, "call",
            MethodType.methodType(Any::class.java, CakeFunction::class.java, Method::class.java, Array<Any?>::class.java),
        )
    }

    private fun byHandle(f: CakeFunction, to: Class<*>, m: Method): Any {
        val h = MethodHandles.insertArguments(CALL, 0, f, m)
            .asCollector(Array<Any?>::class.java, m.parameterCount)
            .asType(MethodType.methodType(m.returnType, m.parameterTypes))
        return MethodHandleProxies.asInterfaceInstance(to, h)
    }

    private fun byProxy(f: CakeFunction, to: Class<*>, m: Method): Any =
        Proxy.newProxyInstance(to.classLoader ?: JavaFunctions::class.java.classLoader, arrayOf(to)) { self, k, args ->
            val a = args ?: emptyArray<Any?>()
            when {
                k.isDefault -> InvocationHandler.invokeDefault(self, k, *a)
                k.declaringClass == Any::class.java -> when (k.name) { // Proxy は、この3つだけをここへ渡す
                    "equals" -> self === a[0]
                    "hashCode" -> System.identityHashCode(self)
                    else -> to.simpleName
                }
                else -> call(f, m, a)
            }
        }

    @JvmStatic fun call(f: CakeFunction, m: Method, args: Array<Any?>): Any? {
        var r: Any = f.run(if (args.isEmpty()) Unit else args[0] ?: Unit)
        for (i in 1..<args.size) r = (r as? CakeFunction ?: throw CakeError(
            "${name(m)} は引数を ${args.size} 個渡しますが、渡した関数の引数は $i 個です", null)).run(args[i] ?: Unit)
        val t = m.returnType
        if (t == Void.TYPE) return null
        return toJavaArg(r, t) ?: if (r === Unit && !t.isPrimitive) null
            else throw CakeError("型が合いません: ${name(m)} に渡した関数は ${t.simpleName} を返す必要がありますが、${CakeRuntime.typeOf(r).label} でした", null)
    }

    fun name(m: Method) = "${m.declaringClass.simpleName} の ${m.name}"
}
