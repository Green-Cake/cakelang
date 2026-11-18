package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol

class NodeTuple(val items: List<INode>) : INode {

    override fun getSymbol() = NodeSymbol.TUPLE

    override fun eval(runtime: CakeRuntime): Any =
        throw RuntimeException("タプル (a, b, ...) は ~ の左辺でのみ使えます")
}