package org.crpth.cake.node

import org.crpth.cake.CakeError
import org.crpth.cake.CakeFunction
import org.crpth.cake.CakeNamespace
import org.crpth.cake.CakeNativeMethod
import org.crpth.cake.CakeRuntime
import org.crpth.cake.type.CakeType
import org.crpth.cake.type.JavaSimpleType
import org.crpth.cake.type.WrapperTypeObject
import org.crpth.cake.NodeSymbol
import org.crpth.cake.type.boxed

fun resolveMember(r: CakeRuntime, t: Any, name: String, typeArgs: List<CakeType>?): Any = when (t) {
    is CakeNamespace -> {
        if (typeArgs != null) throw RuntimeException("namespace のメンバーには型引数を付けられません: $name")
        t.get(r, name)
    }
    is WrapperTypeObject, is JavaSimpleType -> {
        // namespace のメンバーを優先。なければ Java のメソッド
        (if (typeArgs == null) t.namespace(r).find(r, name) else null)
            ?: CakeNativeMethod(t.clazz.boxed(), name, typeArgs)

    }
    is CakeType -> {
        if (typeArgs != null) throw RuntimeException("ゲッターや namespace のメンバーには型引数を付けられません: $name")
        // フィールドのゲッターが優先。なければ namespace のメンバー
        if (t.hasField(name)) t.getter(name) else t.namespace(r).get(r, name)
    }
    else -> throw RuntimeException("'.$name' を使えるのは型だけです: $t")
}

class NodeMember(val target: INode, val name: String, val typeArgNodes: List<INode>? = null) : INode {

    override fun getSymbol() = NodeSymbol.MEMBER

    override fun eval(runtime: CakeRuntime): Any =
        resolveMember(runtime, target.evalAt(runtime), name, typeArgNodes?.let { evalTypeArgs(it, runtime) })

}

// obj$name = obj ~ <objの型>.name
class NodeDollar(val target: INode, val name: String, val typeArgNodes: List<INode>? = null) : INode {

    override fun getSymbol() = NodeSymbol.DOLLAR

    override fun eval(runtime: CakeRuntime): Any {
        val obj = target.evalAt(runtime)
        val type = runtime.memberTypeOf(obj)
        val member = resolveMember(runtime, type, name, typeArgNodes?.let { evalTypeArgs(it, runtime) })
        val f = member as? CakeFunction
            ?: throw RuntimeException("${type}.$name は関数ではないので、obj$$name とは書けません")
        return try {
            f.run(obj)
        } catch (e: CakeError) {
            e.addCallSite(pos)
            throw e
        }
    }
}