package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.type.MaybeNull
import org.crpth.cake.type.MaybeValue

/**
 * l ? r
 *   l が Maybe.Value なら、その value（r は計算しない）
 *   l が Maybe.Null なら、r を計算した値
 *   それ以外なら l
 */
class NodeQuestion(val left: INode, val right: INode) : INode {

    override fun eval(runtime: CakeRuntime): Any = when (val l = left.evalAt(runtime)) {
        is MaybeValue -> l.f0
        is MaybeNull -> right.evalAt(runtime)
        else -> l
    }

}