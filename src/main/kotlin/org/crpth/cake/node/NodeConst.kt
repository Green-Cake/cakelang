package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol

class NodeConst(val value: Any) : INode {

    override fun eval(runtime: CakeRuntime) = value

    override fun getSymbol() = NodeSymbol.CONST

}