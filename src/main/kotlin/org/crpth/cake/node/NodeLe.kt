package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol

class NodeLe(left: INode, right: INode) : AbsNodeBinaryOp(left, right) {

    override fun getSymbol() = NodeSymbol.LE

    override fun eval(runtime: CakeRuntime, l: Any, r: Any): Any = cakeCompare(l, r) <= 0
}