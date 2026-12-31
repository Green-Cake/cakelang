package org.crpth.cake.func

import org.crpth.cake.CakeRuntime
import org.crpth.cake.Scope
import org.crpth.cake.Variable
import org.crpth.cake.node.NodeConst
import org.crpth.cake.node.NodeDestructure
import org.crpth.cake.node.NodeFunction
import org.crpth.cake.node.ReturnSignal
import org.crpth.cake.node.evalAt
import org.crpth.cake.compile.erase

class CakeClosure(val node: NodeFunction, private val runtime: CakeRuntime, private val captured: Scope) : CakeFunction, TailCapable  {

    companion object {
        const val PARAMETER_DEFAULT_NAME = "it"
    }

    override fun run(arg: Any): Any = trampoline(runTail(arg))

    private var paramTypeCache: org.crpth.cake.type.CakeType? = null
    private fun paramType() = node.paramType?.let { te -> paramTypeCache ?: te.erase(runtime).also { paramTypeCache = it } }

    /** 戻り値の型が Maybe のとき、結果を包む */
    private var boxCache: ((Any) -> Any)? = null
    private fun boxed(v: Any): Any {
        val te = node.resultType ?: return v
        val box = boxCache ?: te.erase(runtime).let { t ->
            { x: Any -> t.coerce(x) ?: throw RuntimeException("型が合いません: 関数の値は ${t.label} ですが ${CakeRuntime.typeOf(x).label} でした") }
        }.also { boxCache = it }
        if (v !is TailCall) return box(v)
        v.box = box
        return v
    }

    override fun runTail(arg: Any): Any {
        val watch = runtime.watch
        watch?.enter()
        val saved = runtime.scope
        val frame = Scope(captured)
        frame.returnable = node.param !is CakeArgument.Void
        frame.running = true
        runtime.scope = frame
        try {

            when(val p = node.param) {
                is CakeArgument.Destructuring -> {
                    NodeDestructure(p.names, false, NodeConst(arg)).evalAt(runtime)
                }
                is CakeArgument.Single -> {
                    val t = paramType()
                    val a = if (t == null) arg else t.coerce(arg) ?: throw RuntimeException(
                        "型が合いません: 引数 ${p.name} は ${t.label} ですが ${CakeRuntime.typeOf(arg).label} が渡されました"
                    )
                    frame.declare(p.name, Variable(false, t ?: CakeRuntime.typeOf(a), a))
                }
                CakeArgument.Void -> {
                    val a = paramType()?.coerce(arg) ?: arg
                    frame.declare(PARAMETER_DEFAULT_NAME, Variable(false, CakeRuntime.typeOf(a), a))
                }
            }
            val result = node.block.evalAt(runtime)
            if(result is TailCall) {
                result.popped = frame
                frame.tailExited = true
            }
            return boxed(result)

        } catch (e: ReturnSignal) {
            if (e.target === frame) return boxed(e.value)
            throw e
        } finally {
            frame.running = false
            runtime.scope = saved
            watch?.exit()
        }
    }
}

/** self で終わるカリー化の長さを知っている関数（コンパイル済みの関数） */
interface SelfChained {
    val selfChain: Int
}

fun selfChainLength(f: Any): Int {
    if (f is SelfChained) return f.selfChain
    var cur = (f as? CakeClosure)?.node ?: return 0
    var n = 1
    while (!cur.param.is_self) {
        val inner = cur.block.children.singleOrNull() as? NodeFunction
        if (inner == null || inner.param == CakeArgument.Void) return 0
        cur = inner
        n++
    }
    return n
}

// remaining 個の引数を集めてから、f(a1)...(an)(self) を呼ぶ
class BoundSelf(
    private val f: CakeFunction,
    private val remaining: Int,
    private val self: Any,
    private val got: List<Any> = emptyList()
) : CakeFunction {

    override fun run(arg: Any): Any {
        val next = got + (arg)
        if (next.size < remaining) return BoundSelf(f, remaining, self, next)
        var cur: Any = f
        for (a in next) cur = (cur as? CakeFunction ?: throw RuntimeException("関数ではありません: $cur")).run(a)
        return (cur as? CakeFunction ?: throw RuntimeException("関数ではありません: $cur")).run(self)
    }

}
