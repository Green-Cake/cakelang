package org.crpth.cake.node

import org.crpth.cake.CakeError
import org.crpth.cake.CakeRuntime

class NodeUse(val path: String) : INode {

    override fun eval(runtime: CakeRuntime): Any {
        try {
            runtime.useFile(path)
        } catch (e: CakeError) {
            e.addCallSite(pos)
            throw e
        }
        return Unit
    }
}