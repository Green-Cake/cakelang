package org.crpth.cake.node

import org.crpth.cake.CakeError
import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol
import org.crpth.cake.SourcePos

interface INode {

    fun eval(runtime: CakeRuntime): Any

    fun getSymbol(): NodeSymbol

    fun getSymbolByte(): Byte = getSymbol().byte

    var pos: SourcePos?
        get() = CakeRuntime.NodePositions[this]
        set(value) { CakeRuntime.NodePositions[this] = value }

}

fun INode.evalAt(r: CakeRuntime): Any = try {
    eval(r)
} catch (e: CakeError) {
    throw e
} catch (e: ReturnSignal) {
    throw e
} catch (e: RuntimeException) {
    val p = pos ?: throw e // 位置がなければそのまま。位置を持つ外側のノードが包む
    throw CakeError(e.message ?: e.javaClass.simpleName, p, e)
}
