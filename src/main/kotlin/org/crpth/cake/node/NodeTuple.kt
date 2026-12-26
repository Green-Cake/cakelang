package org.crpth.cake.node

import org.crpth.cake.CakeRuntime

class NodeTuple(val items: List<INode>) : INode {

    override fun eval(runtime: CakeRuntime): Any =
        throw RuntimeException("タプル (a, b, ...) は ~ の左辺でのみ使えます")
}