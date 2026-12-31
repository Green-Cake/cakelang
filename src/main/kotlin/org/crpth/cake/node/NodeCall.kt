package org.crpth.cake.node

import org.crpth.cake.CakeError
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.CakeRuntime
import org.crpth.cake.CakeSeq
import org.crpth.cake.MultiArg
import org.crpth.cake.OverloadSite
import org.crpth.cake.seqOfOne
import org.crpth.cake.VariableOverloaded
import org.crpth.cake.func
import org.crpth.cake.func.TailCall
import org.crpth.cake.func.TailCapable
import org.crpth.cake.type.JavaSimpleType

class NodeCall(val target: INode, val args: List<INode>) : INode {

    private sealed interface Arg

    /**
     * 遅延評価を行う。
     */
    private class Value(v: INode, runtime: CakeRuntime) : Arg {
        // 部分適用の引数は、あとで評価しても、書いた場所のスコープで評価する
        private val scope = runtime.scope
        val value by lazy {
            val saved = runtime.scope
            runtime.scope = scope
            try { v.evalAt(runtime) } finally { runtime.scope = saved }
        }
    }

    private object Underscore : Arg

    var tail = false

    /** コンパイル版で、オーバーロードの選んだ結果を覚えておくところ */
    @JvmField var overloadSite: OverloadSite? = null

    override fun eval(runtime: CakeRuntime): Any {

        val arguments = args.map { if((it as? NodeVar)?.isUnderscore() == true) Underscore else Value(it, runtime) }

        if(arguments.find { it is Underscore } != null)
            return partialApply(runtime, arguments)

        var f = if(target is NodeVar && target.typeArgs == null && runtime.scope.find(target.name) is VariableOverloaded) {
            val typeArgs = arguments.map { CakeRuntime.typeOf((it as Value).value) }
            target.eval(runtime, typeArgs)
        } else if (target is NodeDollar) {
            calleeOf(target, runtime)
        } else {
            target.evalAt(runtime)
        }

        // 組み込みの seq（空の Seq）に 1 つだけ渡した
        if (f === CakeSeq.EMPTY && arguments.size == 1 && (target as? NodeVar)?.name == "seq") return seqOfOne((arguments[0] as Value).value)

        // Java のメソッド: 引数をまとめて渡し、その数で選ぶ
        (f as? MultiArg)?.let { m ->
            return try {
                m.applyAll(arguments.map { (it as Value).value })
            } catch (e: CakeError) {
                throw e.apply { addCallSite(pos) }
            }
        }

        for ((i, v) in arguments.withIndex()) {
            val fn = f as? CakeFunction
                ?: throw RuntimeException("${i + 1}個目の引数の適用先が関数ではありません: $f")

            if (tail && i == arguments.size - 1 && fn is TailCapable)
                return TailCall(fn, (v as Value).value)

            f = try {
                fn.run((v as Value).value)
            } catch (e: CakeError) {
                throw e.apply { addCallSite(pos) }
            }
        }

        return f
    }

    /** obj$m を、位置つきのエラーにして計算する（evalAt と同じ）*/
    private fun calleeOf(t: NodeDollar, runtime: CakeRuntime): Any = object : INode {
        override var pos = t.pos
        override fun eval(runtime: CakeRuntime): Any = t.callee(runtime)
    }.evalAt(runtime)

    private fun partialApply(runtime: CakeRuntime, args: List<Arg>): Any {

        val first = if(target is NodeVar && target.typeArgs == null && runtime.scope.find(target.name) is VariableOverloaded) {
            val typeArgs = args.map { arg -> (arg as? Value)?.value?.let { v -> CakeRuntime.typeOf(v) } ?: CakeRuntime.NothingType }
            target.eval(runtime, typeArgs)
        } else if (target is NodeDollar) {
            calleeOf(target, runtime)
        } else {
            target.evalAt(runtime)
        }

        return function(args.filterIsInstance<Underscore>().size) { list ->

            var f: Any = first as? CakeFunction ?: throw RuntimeException("部分適用先が関数ではありません $first")

            if (f is MultiArg) {
                val rest = list.iterator()
                return@function f.applyAll(args.map { if (it is Value) it.value else rest.next() })
            }

            val iterator = list.iterator()

            for((i, a) in args.withIndex()) {

                val arg = when(a) {
                    Underscore -> {
                        iterator.next()
                    }
                    is Value -> {
                        a.value
                    }
                }

                f = (f as? CakeFunction)?.run(arg) ?: throw RuntimeException("${i + 1}個目の引数の適用先が関数ではありません: $f")

            }

            f

        }

    }

}

fun <R : Any> function(
    n: Int,
    f: (List<Any>) -> R
): CakeFunction {

    require(n > 0)

    fun build(args: List<Any>): CakeFunction =
        func { arg ->
            val newArgs = args + arg

            if (newArgs.size == n) {
                f(newArgs)
            } else {
                build(newArgs)
            }
        }

    return build(emptyList())
}
