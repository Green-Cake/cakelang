package org.crpth.cake.node

import org.crpth.cake.CakeRuntime

/**
 * a && b / a || b
 *   左辺だけで決まるときは、右辺を計算しない（短絡評価）
 */
class NodeLogic(val left: INode, val right: INode, val isAnd: Boolean) : INode {

    val op: String get() = if (isAnd) "&&" else "||"

    override fun eval(runtime: CakeRuntime): Any {
        val l = bool(left.evalAt(runtime), "左辺")
        if (l != isAnd) return l
        return bool(right.evalAt(runtime), "右辺")
    }

    private fun bool(v: Any, side: String): Boolean = v as? Boolean
        ?: throw RuntimeException("$op の${side}は Bool である必要があります（渡された値: ${CakeRuntime.typeOf(v).label}）")
}
