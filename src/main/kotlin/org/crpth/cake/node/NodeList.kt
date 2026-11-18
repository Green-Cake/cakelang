package org.crpth.cake.node

import org.crpth.cake.CakeList
import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol

class NodeList(val items: List<INode>) : INode {

    override fun getSymbol() = NodeSymbol.LIST

    override fun eval(runtime: CakeRuntime): Any = CakeList(items.map { it.evalAt(runtime) })
}