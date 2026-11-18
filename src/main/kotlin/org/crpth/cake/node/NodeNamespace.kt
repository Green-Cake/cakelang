package org.crpth.cake.node

import org.crpth.cake.CakeNamespace
import org.crpth.cake.CakeRuntime
import org.crpth.cake.NamespaceOwner
import org.crpth.cake.NodeSymbol
import org.crpth.cake.Variable

class NodeNamespace(val name: String, val body: NodeBlock) : INode {

    override fun getSymbol() = NodeSymbol.NAMESPACE

    override fun eval(runtime: CakeRuntime): Any {
        val scope = runtime.scope
        val ns = when (val v = scope.findLocal(name)?.value) {
            null -> CakeNamespace({ scope.prefix + name }, scope).also {
                scope.declare(name, Variable(false, CakeRuntime.typeOf(it), it))
            }
            is CakeNamespace -> v
            is NamespaceOwner -> v.namespace(runtime)
            else -> throw RuntimeException("namespace $name: 同じ名前の変数が既にあります")
        }
        ns.add(body)
        return ns
    }
}