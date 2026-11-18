package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol

class NodeEq(left: INode, right: INode) : AbsNodeBinaryOp(left, right) {

    override fun getSymbol() = NodeSymbol.EQ

    override fun eval(runtime: CakeRuntime, l: Any, r: Any): Any = cakeEquals(l, r)
}