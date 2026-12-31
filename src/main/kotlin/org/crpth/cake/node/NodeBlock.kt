package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.type.Boxes

class NodeBlock(val children: List<INode>) : INode {
    override fun eval(runtime: CakeRuntime): Any {

        var ret: Any? = null
        var last: INode? = null

        children.forEach {
            // 途中の文の値は捨てる
            if (last is NodeCall || last is NodeDollar) Boxes.dropped(ret, runtime, last)
            ret = it.evalAt(runtime)
            last = it
        }

        return ret ?: Unit

    }

}