package org.crpth.cake.node

import org.crpth.cake.ISeq
import org.crpth.cake.CakeObject
import org.crpth.cake.CakeRuntime

class NodePlus(left: INode, right: INode) : AbsNodeBinaryOp(left, right) {

    override fun eval(runtime: CakeRuntime, l: Any, r: Any): Any = when {
        l is Number && r is Number -> l.plus(r)
        // @Seq も @Add も実装した型（Set など）は、@Add を使う
        l is CakeObject && r is CakeObject && l is ISeq && Operators.adds(l) -> Operators.binary("+", l, r, this)
        l is ISeq && r is ISeq -> l.joined(r)
        l is ISeq -> l.appended(r)
        r is ISeq -> r.prepended(l)
        l is String || r is String -> l.toString() + r.toString()
        else -> charPlus(l, r) ?: Operators.binary("+", l, r, this)
    }

}
