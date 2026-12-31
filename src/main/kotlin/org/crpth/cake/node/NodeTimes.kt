package org.crpth.cake.node

import org.crpth.cake.CakeRuntime

class NodeTimes(left: INode, right: INode) : AbsNodeBinaryOp(left, right) {

    override fun eval(runtime: CakeRuntime, l: Any, r: Any): Any = when (l) {
        is Number if r is Number -> l.times(r)
        else -> Operators.binary("*", l, r, this)
    }

}