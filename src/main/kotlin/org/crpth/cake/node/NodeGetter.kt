package org.crpth.cake.node

import org.crpth.cake.ISeq
import org.crpth.cake.CakeRuntime

class NodeGetter(left: INode, right: INode): AbsNodeBinaryOp(left, right) {

    override fun eval(runtime: CakeRuntime, l: Any, r: Any): Any = when (l) {
        is ISeq -> l.at(r as Int)
        is Map<*, *> -> l[r]!!
        is org.crpth.cake.CakeBuilder -> l.get(r as Int)
        is List<*> -> l[r as Int] ?: Unit
        else -> if (l.javaClass.isArray) java.lang.reflect.Array.get(l, r as Int) ?: Unit
        else if (org.crpth.cake.isSeqLike(l.javaClass)) org.crpth.cake.elementsOf(l)!!.elementAt(r as Int) ?: Unit
        else throw RuntimeException("# を使えない値です: ${CakeRuntime.typeOf(l).label}")
    }

}