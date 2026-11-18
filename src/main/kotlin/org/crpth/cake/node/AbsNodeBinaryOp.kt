package org.crpth.cake.node

import org.crpth.cake.CakeRuntime

abstract class AbsNodeBinaryOp(val left: INode, val right: INode) : INode {

    abstract fun eval(runtime: CakeRuntime, l: Any, r: Any): Any

    override fun eval(runtime: CakeRuntime) = eval(runtime, left.evalAt(runtime), right.evalAt(runtime))

}