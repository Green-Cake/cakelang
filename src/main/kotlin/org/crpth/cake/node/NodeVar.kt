package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.type.CakeType

class NodeVar private constructor(val name: String, val typeArgs: List<INode>?, val findRoot: Boolean) : INode {

    companion object {

        fun of(name: String, typeArgs: List<INode>?) = NodeVar(name.removeSuffix("!"), typeArgs, name.endsWith('!'))

    }

    override fun eval(runtime: CakeRuntime) = eval(runtime, typeArgs?.let { evalTypeArgs(typeArgs, runtime) } ?: emptyList())

    fun eval(runtime: CakeRuntime, typeArgs: List<CakeType>): Any {
        return (if(findRoot) runtime.rootScope else runtime.scope).find(name)?.getValue(typeArgs) ?: throw RuntimeException(if (name == "Self") "Self は型の namespace の中でのみ使えます" else "未定義の変数: $name")
    }

    fun isUnderscore() = name == "_"

}