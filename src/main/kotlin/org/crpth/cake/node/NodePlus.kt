package org.crpth.cake.node

import org.crpth.cake.CakeDictionary
import org.crpth.cake.ISeq
import org.crpth.cake.CakeRuntime

class NodePlus(left: INode, right: INode) : AbsNodeBinaryOp(left, right) {

    override fun eval(runtime: CakeRuntime, l: Any, r: Any): Any = when {
        l is Number && r is Number -> l.plus(r)
        l is ISeq && r is ISeq -> l.joined(r)
        l is CakeDictionary && r is CakeDictionary -> CakeDictionary(l.seq + r.seq)
        l is Map<*, *> && r is Map<*, *> -> l.plus(r)
        l is ISeq -> l.appended(r)
        r is ISeq -> r.prepended(l)
        l is String || r is String -> l.toString() + r.toString()
        else -> charPlus(l, r) ?: throw RuntimeException("Cannot evaluate $l + $r")
    }

}
