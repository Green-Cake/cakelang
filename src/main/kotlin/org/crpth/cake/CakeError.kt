package org.crpth.cake

import org.crpth.cake.node.INode
import org.crpth.cake.node.ReturnSignal

class CakeError(val reason: String, pos: SourcePos?, cause: Throwable? = null) :
    RuntimeException(reason, cause) {

    // 先頭は例外が起きた場所、以降は呼び出し元（内側から外側）
    val trace = mutableListOf<SourcePos>()

    init { if (pos != null) trace.add(pos) }

    fun addCallSite(pos: SourcePos?) {
        if (pos != null && trace.lastOrNull() != pos) trace.add(pos)
    }

    override val message: String
        get() = buildString {
            val first = trace.firstOrNull()
            append(if (first != null) "$first: $reason" else reason)
            val rest = trace.drop(1)
            for (p in rest.take(MAX_TRACE)) append("\n    at $p")
            if (rest.size > MAX_TRACE) append("\n    ... 他 ${rest.size - MAX_TRACE} 件")
        }

    companion object { private const val MAX_TRACE = 12 }

}
