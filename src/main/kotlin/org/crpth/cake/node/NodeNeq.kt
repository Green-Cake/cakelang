package org.crpth.cake.node

import org.crpth.cake.CakeRuntime

class NodeNeq(left: INode, right: INode) : AbsNodeBinaryOp(left, right) {

    override fun eval(runtime: CakeRuntime, l: Any, r: Any): Any = !cakeEquals(l, r)
}