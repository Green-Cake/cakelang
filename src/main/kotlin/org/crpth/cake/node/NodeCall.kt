package org.crpth.cake.node

import org.crpth.cake.CakeFunction
import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol

class NodeCall(val target: INode, val args: List<INode>) : INode {
    override fun eval(runtime: CakeRuntime): Any {
        var f: Any = target.evalAt(runtime)
        for ((i, v) in args.map { it.evalAt(runtime) }.withIndex()) {
            val fn = f as? CakeFunction
                ?: throw RuntimeException("${i + 1}個目の引数の適用先が関数ではありません: $f")
            f = fn.run(v)
        }
        return f
    }

    override fun getSymbol() = NodeSymbol.CALL

}