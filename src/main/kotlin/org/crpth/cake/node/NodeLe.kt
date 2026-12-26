package org.crpth.cake.node

import org.crpth.cake.CakeRuntime

class NodeLe(left: INode, right: INode) : AbsNodeBinaryOp(left, right) {

    override fun eval(runtime: CakeRuntime, l: Any, r: Any): Any = cakeCompare(l, r) <= 0
}