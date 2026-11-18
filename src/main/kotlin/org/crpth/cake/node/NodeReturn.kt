package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol
import org.crpth.cake.Scope

class ReturnSignal(val target: Scope, val value: Any) :
    RuntimeException("return の戻り先の関数が見つかりません", null, false, false)

class NodeReturn(val value: INode?) : INode {

    override fun getSymbol() = NodeSymbol.RETURN

    override fun eval(runtime: CakeRuntime): Any {
        val v = value?.evalAt(runtime) ?: Unit
        val target = runtime.scope.returnTarget()
            ?: throw RuntimeException("return は引数付きの関数 { x | ... } の中でのみ使えます")
        if (!target.running) throw RuntimeException("return: 戻り先の関数は既に終了しています")
        throw ReturnSignal(target, v)
    }
}