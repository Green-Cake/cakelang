package org.crpth.cake

import org.crpth.cake.type.CakeType
import org.crpth.cake.type.boxed
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class CakeNativeMethod(
    private val owner: Class<*>,
    private val name: String,
    private val paramTypes: List<CakeType>?   // null なら引数から推論
) : CakeFunction {

    // 名前が一致する非 static メソッド（bridge は後ろに回す）
    private val candidates: List<Method> = owner.methods
        .filter { it.name == name && !Modifier.isStatic(it.modifiers) }
        .sortedBy { it.isBridge }

    init {
        if (candidates.isEmpty())
            throw RuntimeException("${owner.simpleName} に '$name' というメソッドがありません")
    }

    // <...> 指定時は、その型に完全一致するメソッドをここで解決する
    private val explicit: Method? = paramTypes?.let { pts ->
        val wanted = pts.map { it.clazz.boxed() }
        candidates.firstOrNull { m ->
            val ps = m.parameterTypes
            ps.size == wanted.size && ps.indices.all { ps[it].boxed() == wanted[it] }
        } ?: throw RuntimeException(
            "${owner.simpleName} に $name(${pts.joinToString(", ") { it.label }}) というメソッドがありません"
        )
    }

    // 最初の引数がレシーバ
    override fun run(arg: Any): Any {
        if (!owner.isInstance(arg)) throw RuntimeException(
            "${owner.simpleName}.$name のレシーバは ${owner.simpleName} である必要があります" +
                    "（渡された値: ${arg}）"
        )

        return try {
            step(arg, emptyList())
        } catch (e: Throwable) {
            if(e is CakeError) throw e
            else Fail
        }
    }

    // 呼べるなら呼ぶ。まだ引数が足りないなら続きを待つ関数を返す
    private fun step(receiver: Any, got: List<Any>): Any {
        pick(got)?.let { return invoke(it, receiver, got) }
        if (!canContinue(got)) throw RuntimeException(
            "${owner.simpleName}.$name に合うメソッドがありません（引数: ${got.joinToString(", ") { it.javaClass.simpleName }}）"
        )
        return object : CakeFunction {
            override fun run(arg: Any): Any {
                val a = arg
                return step(receiver, got.plus(listOf(convert(got.size, a))))
            }
        }
    }

    // <...> 指定時は型に合わせて変換・検査し、推論時はそのまま通す
    private fun convert(i: Int, a: Any): Any {
        val pts = paramTypes ?: return a
        return pts[i].coerce(a) ?: throw RuntimeException(
            "型が合いません: ${owner.simpleName}.$name の${i + 1}番目の引数は ${pts[i].label} ですが ${a.javaClass.simpleName} が渡されました"
        )
    }

    private fun accepts(p: Class<*>, a: Any) = p.boxed().isInstance(a)

    private fun moreSpecific(a: Method, b: Method) =
        a.parameterTypes.indices.all { b.parameterTypes[it].boxed().isAssignableFrom(a.parameterTypes[it].boxed()) }

    // 引数がちょうど揃っていて、型が合うメソッド（複数なら最も具体的なもの）
    private fun pick(got: List<Any>): Method? {
        if (explicit != null) return if (got.size == explicit.parameterCount) explicit else null
        return candidates
            .filter { m -> m.parameterCount == got.size && got.indices.all { accepts(m.parameterTypes[it], got[it]) } }
            .reduceOrNull { a, b -> if (moreSpecific(b, a) && !moreSpecific(a, b)) b else a }
    }

    // 引数がまだ足りないだけで、続きがありうるか
    private fun canContinue(got: List<Any>): Boolean {
        if (explicit != null) return got.size < explicit.parameterCount
        return candidates.any { m ->
            m.parameterCount > got.size && got.indices.all { accepts(m.parameterTypes[it], got[it]) }
        }
    }

    private fun invoke(m: Method, receiver: Any, args: List<Any>): Any = try {
        m.invoke(receiver, *args.toTypedArray()) ?: Unit
    } catch (e: InvocationTargetException) {
        throw RuntimeException("${owner.simpleName}.$name が例外を投げました: ${e.targetException}", e.targetException)
    } catch (e: ReflectiveOperationException) {
        throw RuntimeException("${owner.simpleName}.$name を呼べません: $e")
    }
}