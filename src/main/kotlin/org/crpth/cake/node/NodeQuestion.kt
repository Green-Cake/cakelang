package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.type.Boxes
import org.crpth.cake.type.MaybeValue

/**
 * l ? r
 *   l が Maybe.Value か Result.Value なら、その value（r は計算しない）
 *   l が Maybe.Null か Result.Error なら、r を計算した値
 *   l が trait Box を実装した型の値なら、unwrap の結果で同じようにする
 *   それ以外なら l
 */
class NodeQuestion(val left: INode, val right: INode) : INode {

    override fun eval(runtime: CakeRuntime): Any = when (val l = left.evalAt(runtime)) {
        is MaybeValue -> l.f0
        else -> Boxes.unwrap(l) ?: right.evalAt(runtime)
    }

}