package org.crpth.cake.node

import org.crpth.cake.CakeNamespace
import org.crpth.cake.CakeNativeMethod
import org.crpth.cake.CakeObject
import org.crpth.cake.CakeRuntime
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.func.SelfChained
import org.crpth.cake.func.TailForwarder
import org.crpth.cake.func.selfChainLength
import org.crpth.cake.type.CakeEnum
import org.crpth.cake.type.CakeTypeObject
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
            ?: (t as? CakeTypeObject)?.javaOwner(name)?.let { CakeNativeMethod(it, name, typeArgs) } // Java の親のメソッド
            ?: t.namespace(r).get(r, name, typeArgs ?: emptyList())
    }
    else -> throw RuntimeException("'.$name' を使えるのは型だけです: $t")
}

class NodeMember(val target: INode, val name: String, val typeArgNodes: List<INode>? = null) : INode {

    override fun eval(runtime: CakeRuntime): Any {
        val t = target.evalAt(runtime)
        val m = resolveMember(runtime, t, name, typeArgNodes?.let { evalTypeArgs(it, runtime) })
        // U.m に、m を上書きしたサブタイプの値を渡すと、上書きした方を呼ぶ（u$m と同じ）
        val owner = if (t is CakeEnum) t.base?.takeIf { name !in t.variants } else (t as? CakeTypeObject)?.takeIf { it.enumOf == null }
        if (owner != null && m is CakeFunction && m !is CakeNativeMethod && m !is VirtualMember && !owner.hasField(name)) {
            val n = selfChainLength(m)
            if (n >= 1) return VirtualMember(m, owner, name, n)
        }
        return m
    }

}

/** 型 owner のメソッド name。最後に受け取る self の型が上書きしていれば、それを呼ぶ */
class VirtualMember(
    /** null なら、値のない let（バリアントが必ず実装する）*/
    private val f: CakeFunction?, private val owner: CakeTypeObject, private val name: String,
    override val selfChain: Int, private val got: List<Any> = emptyList(),
) : TailForwarder(), SelfChained {
    override fun runTail(arg: Any): Any {
        if (selfChain > 1) return VirtualMember(f, owner, name, selfChain - 1, got + arg)
        val t = (arg as? CakeObject)?.type
        var cur: Any = if (t != null && t !== owner && t.isA(owner)) t.member(name) else f ?: throw RuntimeException("${owner.label} の $name には ${owner.label} の値が必要です（渡された値: $arg）")
        for (a in got) cur = (cur as CakeFunction).run(a)
        return (cur as? CakeFunction ?: throw RuntimeException("関数ではありません: $cur")).runTail(arg)
    }
}


/** 同じ名前のメソッドがなければ、public static フィールドの値（Math.PI、Integer.MAX_VALUE など）*/
private fun staticField(c: Class<*>, name: String, typeArgs: List<CakeType>?): Any? {
    if (typeArgs != null || c.methods.any { it.name == name }) return null
    val f = try { c.getField(name) } catch (_: NoSuchFieldException) { return null }
    return if (java.lang.reflect.Modifier.isStatic(f.modifiers)) f.get(null) else null
}
