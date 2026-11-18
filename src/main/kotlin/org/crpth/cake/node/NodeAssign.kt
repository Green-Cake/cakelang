package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol

class NodeAssign(val name: String, val valueNode: INode) : INode {
    override fun eval(runtime: CakeRuntime): Any {
        val variable = runtime.scope.find(name) ?: throw RuntimeException("未定義の変数: $name")
        if (!variable.mutable) throw RuntimeException("val には再代入できません: $name")

        val raw = valueNode.evalAt(runtime)
        val v = variable.type.coerce(raw) ?: throw RuntimeException(
            "型が合いません: $name は ${variable.type.label} ですが ${CakeRuntime.typeOf(raw).label} が代入されました"
        )
        variable.value = v
        return v
    }

    override fun getSymbol() = NodeSymbol.ASSIGN

}