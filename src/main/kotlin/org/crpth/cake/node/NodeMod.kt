package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol

class NodeMod(left: INode, right: INode) : AbsNodeBinaryOp(left, right) {

    override fun getSymbol() = NodeSymbol.MOD

    override fun eval(runtime: CakeRuntime, l: Any, r: Any): Any = when (l) {
        is Number if r is Number -> l.mod(r)
        else -> throw RuntimeException()
    }

}