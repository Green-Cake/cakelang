package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol

class NodeNeq(left: INode, right: INode) : AbsNodeBinaryOp(left, right) {

    override fun getSymbol() = NodeSymbol.NEQ

    override fun eval(runtime: CakeRuntime, l: Any, r: Any): Any = !cakeEquals(l, r)
}