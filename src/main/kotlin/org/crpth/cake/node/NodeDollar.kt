package org.crpth.cake.node

import org.crpth.cake.func.BoundSelf
import org.crpth.cake.CakeError
import org.crpth.cake.CakeNativeMethod
import org.crpth.cake.BoundNative
import org.crpth.cake.type.CakeTypeObject
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.CakeRuntime
import org.crpth.cake.func.selfChainLength

/**
 * 左辺を省いた $name の左辺（self と it の両方が見えるとき）:
 * self に name というフィールドか関数があれば self、なければ it
 */
class NodeDollarSubject(val self: INode, val it: INode, val name: String) : INode {
    override fun eval(runtime: CakeRuntime): Any {
        val s = self.evalAt(runtime)
        return if (hasMember(runtime, s, name)) s else it.evalAt(runtime)
    }
}

/** obj$name が使えるか（フィールド、namespace のメンバー、Java のメソッド）*/
fun hasMember(runtime: CakeRuntime, obj: Any, name: String): Boolean {
    val t = CakeRuntime.memberTypeOf(obj)
    if (t.hasField(name)) return true
    if (try { (t.namespace(runtime).find(runtime, name) ?: org.crpth.cake.CakeSeq.Type.defaultFor(t, name)) != null } catch (_: RuntimeException) { false }) return true
    if (t is org.crpth.cake.type.JavaSimpleType || t is org.crpth.cake.type.WrapperTypeObject) return t.clazz.methods.any { it.name == name }
    return false
}

// obj$name = obj ~ <objの型>.name
class NodeDollar(val target: INode?, val name: String, val typeArgNodes: List<INode>? = null) : INode {

    override fun eval(runtime: CakeRuntime): Any = access(runtime, targetValue(runtime), called = false)

    /** (a, b) ~ obj$m の obj$m。Java のメソッドは、引数を受け取ってから選ぶために、呼ばずに返す */
    fun callee(runtime: CakeRuntime): Any = access(runtime, targetValue(runtime), called = true)

    private fun targetValue(runtime: CakeRuntime): Any =
        target?.evalAt(runtime) ?: runtime.scope.findLocal("self")?.getValue() ?: runtime.scope.findLocal("it")?.getValue() ?: throw CakeError("self, itはいずれも定義されていません", pos)

    /** obj$name の値 */
    fun access(runtime: CakeRuntime, obj: Any, called: Boolean): Any {

        // <型> を書いていないときは null（namespace のメンバーを先に探すため。emptyList だと Java のメソッドしか探さない）
        val typeArgs = typeArgNodes?.let { evalTypeArgs(it, runtime) }

        val type = CakeRuntime.memberTypeOf(obj)
        val member = resolveMember(runtime, type, name, typeArgs)
        // trait の let x@Int のような（self を受け取らない）メンバーは、値そのもの
        if (type is CakeTypeObject && name in type.properties) return member
        val f = member as? CakeFunction
            ?: throw RuntimeException("${type.namespace(runtime)}.$name は関数ではないので、obj$name とは書けません")
        if (f is CakeNativeMethod) return if (called) BoundNative(f, obj) else f.bind(obj)
        val n = selfChainLength(f)
        if (n >= 2) return BoundSelf(f, n - 1, obj) // self は最後。残りの引数を待つ
        return try {
            f.run(obj)
        } catch (e: CakeError) {
            e.addCallSite(pos)
            throw e
        }
    }
}