package org.crpth.cake.node

import org.crpth.cake.CakeRuntime

class NodeSeq(val items: List<INode>) : INode {

    override fun eval(runtime: CakeRuntime): Any {

        val fixedScope = runtime.scope

        return org.crpth.cake.ItemsSeq(items.size) { i ->

            val pooled = runtime.scope

            runtime.scope = fixedScope

            try {

                items[i].evalAt(runtime)

            } finally {
                runtime.scope = pooled
            }
        }

    }

}