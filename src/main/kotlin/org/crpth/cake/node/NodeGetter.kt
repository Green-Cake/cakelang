package org.crpth.cake.node

import org.crpth.cake.CakeList
import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol

class NodeGetter(left: INode, right: INode): AbsNodeBinaryOp(left, right) {

    override fun getSymbol() = NodeSymbol.GETTER

    override fun eval(runtime: CakeRuntime, l: Any, r: Any): Any = when (l) {
        is CakeList -> l.get(r as Int)
        is Map<*, *> -> l[r]!!
        else -> throw RuntimeException()
    }

}