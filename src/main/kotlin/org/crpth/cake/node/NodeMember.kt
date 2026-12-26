package org.crpth.cake.node

import org.crpth.cake.CakeNamespace
import org.crpth.cake.CakeNativeMethod
import org.crpth.cake.CakeRuntime
import org.crpth.cake.CakeSeq
import org.crpth.cake.type.CakeType
import org.crpth.cake.type.JavaSimpleType
import org.crpth.cake.type.WrapperTypeObject
import org.crpth.cake.type.boxed

fun resolveMember(r: CakeRuntime, t: Any, name: String, typeArgs: List<CakeType>?): Any = when (t) {
    is CakeNamespace -> {
        t.get(r, name, typeArgs ?: emptyList())
    }
    is WrapperTypeObject, is JavaSimpleType -> {
        // namespace のメンバーを優先。なければ Java のメソッド
        (if (typeArgs == null) t.namespace(r).find(r, name) else null)
            ?: staticField(t.clazz.boxed(), name, typeArgs)
            ?: CakeNativeMethod(t.clazz.boxed(), name, typeArgs)

    }
    is CakeType -> {
        if (t.hasField(name)) t.getter(name)
        else t.namespace(r).find(r, name, typeArgs ?: emptyList())
            ?: CakeSeq.Type.defaultFor(t, name) // @Seq を実装した型の map など
            ?: t.namespace(r).get(r, name, typeArgs ?: emptyList())
    }
    else -> throw RuntimeException("'.$name' を使えるのは型だけです: $t")
}

class NodeMember(val target: INode, val name: String, val typeArgNodes: List<INode>? = null) : INode {

    override fun eval(runtime: CakeRuntime): Any =
        resolveMember(runtime, target.evalAt(runtime), name, typeArgNodes?.let { evalTypeArgs(it, runtime) })

}


/** 同じ名前のメソッドがなければ、public static フィールドの値（Math.PI、Integer.MAX_VALUE など）*/
private fun staticField(c: Class<*>, name: String, typeArgs: List<CakeType>?): Any? {
    if (typeArgs != null || c.methods.any { it.name == name }) return null
    val f = try { c.getField(name) } catch (_: NoSuchFieldException) { return null }
    return if (java.lang.reflect.Modifier.isStatic(f.modifiers)) f.get(null) else null
}
