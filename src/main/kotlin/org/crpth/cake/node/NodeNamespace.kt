package org.crpth.cake.node

import org.crpth.cake.CakeNamespace
import org.crpth.cake.CakeRuntime
import org.crpth.cake.NamespaceOwner
import org.crpth.cake.Scope
import org.crpth.cake.ValueTyped
import org.crpth.cake.Variable
import org.crpth.cake.VariableOverloaded

class NodeNamespace(val name: String, val body: INode) : INode {

    /** 本体を、書いた場所の名前が見えるスコープで実行してから、型の namespace に移す */
    private class Extension(private val body: INode, private val at: Scope, private val target: CakeNamespace) : INode {
        override fun eval(runtime: CakeRuntime): Any {
            val scope = Scope(at, target.scope.prefix)
            target.scope.findLocal("Self")?.let { scope.adopt("Self", it) }
            val saved = runtime.scope
            runtime.scope = scope
            try { body.evalAt(runtime) } finally { runtime.scope = saved }
            for (n in scope.localNames()) if (n != "Self") {
                if (target.scope.findLocal(n) != null) throw RuntimeException("変数が既に宣言されています: ${target.fullName}.$n")
                target.scope.adopt(n, scope.findLocal(n)!!)
            }
            return Unit
        }
    }

    companion object {
        val BUILTIN = setOf("Int", "Double", "String", "Bool", "Long", "Float", "Short", "Byte", "Char", "Unit", "Seq", "Function")
    }

    override fun eval(runtime: CakeRuntime): Any {
        val scope = runtime.scope
        // 組み込みの型（Seq、String など）には、どこに書いても、その型に足す
        val variable = scope.findLocal(name)
        if (variable == null && name in BUILTIN && scope !== runtime.rootScope) {
            val type = runtime.rootScope.findLocal(name)?.getValue()
            if (type is NamespaceOwner) return type.namespace(runtime).also { it.add(Extension(body, scope, it)) }
        }


        val ns = if(variable is VariableOverloaded) {

            if(variable.values[emptyList()]?.value !is CakeNamespace?)
                throw RuntimeException("namespace $name: 同じ名前の変数が既にあります")

            variable.values[emptyList()]?.value as CakeNamespace? ?: CakeNamespace({ scope.prefix + name }, scope).also {
                variable.put(emptyList(), ValueTyped(CakeRuntime.typeOf(it), it))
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