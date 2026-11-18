package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.type.CakeType
import org.crpth.cake.type.JavaSimpleType
import org.crpth.cake.type.WrapperTypeObject
import org.crpth.cake.NodeSymbol

class NodeClassRef(val className: String, val paramNodes: List<INode>?) : INode {
    @Suppress("UNCHECKED_CAST")
    override fun eval(runtime: CakeRuntime): Any {

        val clazz = try {
            Class.forName(className) as Class<Any>
        } catch (_: ClassNotFoundException) {
            throw RuntimeException("クラスが見つかりません: $className")
        }

        val paramTypes = if(paramNodes!=null) evalTypeArgs(paramNodes, runtime) else null
        return CakeType.wrap(clazz, paramTypes)
    }

    override fun getSymbol() = NodeSymbol.CLASS_REF

}

fun evalTypeArgs(nodes: List<INode>, r: CakeRuntime): List<CakeType> =
    nodes.mapIndexed { i, node ->
        node.evalAt(r) as CakeType
    }

