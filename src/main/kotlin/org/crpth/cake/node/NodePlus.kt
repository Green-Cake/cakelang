package org.crpth.cake.node

import org.crpth.cake.CakeList
import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol

class NodePlus(left: INode, right: INode) : AbsNodeBinaryOp(left, right) {

    override fun getSymbol() = NodeSymbol.PLUS

    override fun eval(runtime: CakeRuntime, l: Any, r: Any): Any = when {
        l is String || r is String -> l.toString() + r.toString()
        l is Number && r is Number -> l.plus(r)
        l is CakeList && r is CakeList -> l.plus(r)
        l is Map<*, *> && r is Map<*, *> -> l.plus(r)
        else -> throw RuntimeException()
    }

}