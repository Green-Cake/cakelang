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
import org.crpth.cake.type.Boxes
import org.crpth.cake.type.BuiltinResult
import org.crpth.cake.type.ResultGuard
import org.crpth.cake.type.ResultType
import org.crpth.cake.type.boxType

class CakeClosure(val node: NodeFunction, private val runtime: CakeRuntime, private val captured: Scope) : CakeFunction, TailCapable  {

    companion object {
        const val PARAMETER_DEFAULT_NAME = "it"
    }

    override fun run(arg: Any): Any = trampoline(runTail(arg))

    private var paramTypeCache: org.crpth.cake.type.CakeType? = null
    /** 本体の最後の式 */
    val last get() = node.block.children.lastOrNull()

    private fun paramType() = paramTypeCache ?: node.paramType?.erase(runtime)?.also { paramTypeCache = it }
        ?: node.boxParam?.let { te -> te.boxType(runtime).also { if (it == null) node.boxParam = null; paramTypeCache = it } }

    /** 戻り値の型が Maybe や Result のとき、結果を包む関数 */
    private var boxCache: ((Any) -> Any)? = null
    private fun resultBox(): ((Any) -> Any)? {
        boxCache?.let { return it }
        val te = node.resultType ?: node.boxResult ?: return null
        val t = te.boxType(runtime)
        if (t == null) { node.boxResult = null; return null }
        val box = { x: Any -> t.coerce(x) ?: throw RuntimeException("型が合いません: 関数の値は ${t.label} ですが ${CakeRuntime.typeOf(x).label} でした") }
        return (if (t is ResultType) ResultGuard(box) else box).also { boxCache = it }
    }
    private fun boxed(v: Any, box: ((Any) -> Any)?): Any {
        if (box == null) return v
        if (v !is TailCall) return box(v)
        return Boxes.attach(v, box)
    }

    override fun runTail(arg: Any): Any {
        val watch = runtime.watch
        watch?.enter()
        val saved = runtime.scope
        val frame = Scope(captured)
        frame.returnable = node.param !is CakeArgument.Void
        frame.running = true
        runtime.scope = frame
        var box: ((Any) -> Any)? = null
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
            box = resultBox()
            val result = node.block.evalAt(runtime)
            if(result is TailCall) {
                result.popped = frame
                frame.tailExited = true
            }
            return boxed(result, box)

        } catch (e: ReturnSignal) {
            if (e.target === frame) return boxed(e.value, box)
            throw e
        } catch (e: Exception) {
            if (box is ResultGuard) return BuiltinResult.failure(e) // 戻り値の型が Result の関数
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
