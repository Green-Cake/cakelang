package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol

class NodeBlock(val children: List<INode>) : INode {
    override fun eval(runtime: CakeRuntime): Any {

        var ret: Any? = null

        children.forEach {
            ret = it.evalAt(runtime)
        }

        return ret ?: Unit

    }

    override fun getSymbol() = NodeSymbol.BLOCK
}