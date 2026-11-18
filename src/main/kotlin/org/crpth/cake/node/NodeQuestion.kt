package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.Fail
import org.crpth.cake.NodeSymbol

class NodeQuestion(val left: INode, val right: INode) : INode {

    override fun eval(runtime: CakeRuntime): Any = when (val l = left.evalAt(runtime)) {
        is Fail -> right.evalAt(runtime)
        else -> l
    }

    override fun getSymbol() = NodeSymbol.QUESTION

}