package org.crpth.cake.node

import org.crpth.cake.CakeField
import org.crpth.cake.CakeRuntime
import org.crpth.cake.type.CakeType
import org.crpth.cake.type.CakeTypeObject
import org.crpth.cake.NodeSymbol

class NodeRecordType(val fields: List<Pair<String, INode>>, val body: NodeBlock? = null) : INode {

    override fun getSymbol() = NodeSymbol.RECORD_TYPE

    override fun eval(runtime: CakeRuntime): Any {
        val type = CakeTypeObject(fields.map { (name, typeNode) ->
            val t = typeNode.evalAt(runtime)
            CakeField(name, t as? CakeType
                ?: throw RuntimeException("フィールド '$name' の型指定が型ではありません: $t"))
        }, runtime.scope)
        if (body != null) type.namespace(runtime).add(body)
        return type
    }

}