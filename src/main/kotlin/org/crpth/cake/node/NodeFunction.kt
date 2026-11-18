package org.crpth.cake.node

import org.crpth.cake.CakeFunction
import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol
import org.crpth.cake.Scope
import org.crpth.cake.Variable

// 関数本体は呼び出しごとに新しいスコープを作り、親は定義時のスコープにする
class NodeFunction(val block: NodeBlock, val param: String? = null) : INode {

    override fun getSymbol() = NodeSymbol.FUNCTION

    override fun eval(runtime: CakeRuntime): Any {
        val captured = runtime.scope
        return object : CakeFunction {
            override fun run(arg: Any): Any {
                val saved = runtime.scope
                val frame = Scope(captured)
                frame.returnable = param != null
                frame.running = true
                runtime.scope = frame
                try {
                    frame.declare(param ?: "it", Variable(false, CakeRuntime.typeOf(arg), arg))
                    return block.evalAt(runtime)
                } catch (e: ReturnSignal) {
                    if (e.target === frame) return e.value
                    throw e
                } finally {
                    frame.running = false
                    runtime.scope = saved
                }
            }
        }
    }
}