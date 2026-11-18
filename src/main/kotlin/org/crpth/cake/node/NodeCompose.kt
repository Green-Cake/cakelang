package org.crpth.cake.node

import org.crpth.cake.CakeFunction
import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol
import org.crpth.cake.func

class NodeCompose(val left: INode, val right: INode) : INode {

    override fun eval(runtime: CakeRuntime): Any {

        when (val l = left.evalAt(runtime)) {
            is CakeFunction -> {

                val r = right.evalAt(runtime) as? CakeFunction ?: throw RuntimeException()

                return func { arg ->
                    r.run(l.run(arg))
                }

            }
            else -> {

                val r = right.evalAt(runtime)

                return mapOf(l to r)

            }
        }

    }

    override fun getSymbol() = NodeSymbol.COMPOSE

}