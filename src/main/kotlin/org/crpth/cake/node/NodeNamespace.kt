package org.crpth.cake.node

import org.crpth.cake.CakeNamespace
import org.crpth.cake.CakeRuntime
import org.crpth.cake.NamespaceOwner
import org.crpth.cake.ValueTyped
import org.crpth.cake.Variable
import org.crpth.cake.VariableOverloaded

class NodeNamespace(val name: String, val body: INode) : INode {

    override fun eval(runtime: CakeRuntime): Any {
        val scope = runtime.scope
        val variable = scope.findLocal(name)


        val ns = if(variable is VariableOverloaded) {

            if(variable.values[emptyList()]?.value !is CakeNamespace?)
                throw RuntimeException("namespace $name: 同じ名前の変数が既にあります")

            variable.values[emptyList()]?.value as CakeNamespace? ?: CakeNamespace({ scope.prefix + name }, scope).also {
                variable.values[emptyList()] = ValueTyped(CakeRuntime.typeOf(it), it)
            }

        } else when (val v = variable?.getValue()) {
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