package org.crpth.cake.node

import org.crpth.cake.type.WrapperTypeObject
import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol
import org.crpth.cake.Variable

class NodeVarDecl(val name: String, val mutable: Boolean, val init: INode) : INode {

    override fun getSymbol() = NodeSymbol.VAR_DECL

    override fun eval(runtime: CakeRuntime): Any {
        val v = init.evalAt(runtime)
        if (v is WrapperTypeObject) v.name = runtime.scope.prefix + name
        runtime.scope.declare(name, Variable(mutable, CakeRuntime.typeOf(v), v))
        return v
    }
}