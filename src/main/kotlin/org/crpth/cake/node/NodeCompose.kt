package org.crpth.cake.node

import org.crpth.cake.func.CakeFunction
import org.crpth.cake.CakeRuntime
import org.crpth.cake.func

class NodeCompose(val left: INode, val right: INode) : INode {

    override fun eval(runtime: CakeRuntime): Any {

        when (val l = left.evalAt(runtime)) {

            is CakeFunction if l !is org.crpth.cake.type.JavaSimpleType -> {

                val r = right.evalAt(runtime) as? CakeFunction ?: throw RuntimeException()

                return func { arg -> r.run(l.run(arg)) }

            }
            else -> {

                throw RuntimeException("& は関数の合成に使います。左辺が関数ではありません: $l（キーと値の表は #(キー: 値) と書きます）")

            }
        }

    }

}