package org.crpth.cake.node

import org.crpth.cake.CakeRuntime

class NodeConst(val value: Any) : INode {

    override fun eval(runtime: CakeRuntime) = value

}