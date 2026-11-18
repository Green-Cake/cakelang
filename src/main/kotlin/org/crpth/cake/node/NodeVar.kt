package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol

class NodeVar(val name: String, val findRoot: Boolean) : INode {

    companion object {

        fun of(name: String) = NodeVar(name.removeSuffix("!"), name.endsWith('!'))

    }

    override fun getSymbol() = NodeSymbol.VAR

    override fun eval(runtime: CakeRuntime) = (if(findRoot) runtime.rootScope else runtime.scope).find(name)?.value ?: throw RuntimeException(
        if (name == "Self") "Self は型の namespace の中でのみ使えます" else "未定義の変数: $name"
    )
}