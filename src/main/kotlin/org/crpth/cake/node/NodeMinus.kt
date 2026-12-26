package org.crpth.cake.node

import org.crpth.cake.CakeRuntime

class NodeMinus(left: INode, right: INode) : AbsNodeBinaryOp(left, right) {

    override fun eval(runtime: CakeRuntime, l: Any, r: Any): Any = when (l) {
        is Number if r is Number -> l.minus(r)
        else -> charMinus(l, r) ?: throw RuntimeException("Cannot evaluate $l - $r")
    }

}
