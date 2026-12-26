package org.crpth.cake.node

import org.crpth.cake.CakeField
import org.crpth.cake.CakeRuntime
import org.crpth.cake.compile.TypeExpr
import org.crpth.cake.type.CakeType
import org.crpth.cake.type.CakeTypeObject

/**
 * [name@型, impl<Trait> name@型] { 本体 }
 *   impls … trait のメンバーを実装するフィールド: (trait を指す式, フィールド名)
 *   implArgs … impls の trait に付けた型引数（impl<Box<Int>> の Int）。型検査だけが使う
 */
class NodeRecordType(
    val fields: List<Pair<String, INode>>,
    val body: INode? = null,
    val impls: List<Pair<INode, String>> = emptyList(),
    val implArgs: List<List<TypeExpr>> = emptyList(),
) : INode {

    override fun eval(runtime: CakeRuntime): Any {
        val type = CakeTypeObject(fields.map { (name, typeNode) ->
            val t = typeNode.evalAt(runtime)
            CakeField(name, t as? CakeType
                ?: throw RuntimeException("フィールド '$name' の型指定が型ではありません: $t"))
        }, runtime.scope, this)
        type.runtime = runtime
        if (body != null) type.namespace(runtime).add(body)
        if (impls.isNotEmpty()) type.namespace(runtime).add(NodeFieldImpls(impls).also { it.pos = pos }) // 本体のあとに
        return type
    }

}