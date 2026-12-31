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
    if (t is CakeTypeObject && t.javaOwner(name) != null) return true
    if (t is org.crpth.cake.type.JavaSimpleType || t is org.crpth.cake.type.WrapperTypeObject) return t.clazz.methods.any { it.name == name }
    return false
}

// obj$name = obj ~ <objの型>.name
// viaSuper … super$name（target は self）。囲んでいる型が上書きする前の、親のメンバー
class NodeDollar(val target: INode?, val name: String, val typeArgNodes: List<INode>? = null, val viaSuper: Boolean = false) : INode {

    override fun eval(runtime: CakeRuntime): Any = access(runtime, targetValue(runtime), called = false)

    /** (a, b) ~ obj$m の obj$m。Java のメソッドは、引数を受け取ってから選ぶために、呼ばずに返す */
    fun callee(runtime: CakeRuntime): Any = access(runtime, targetValue(runtime), called = true)

    private fun targetValue(runtime: CakeRuntime): Any =
        target?.evalAt(runtime) ?: runtime.scope.findLocal("self")?.getValue() ?: runtime.scope.findLocal("it")?.getValue() ?: throw CakeError("self, itはいずれも定義されていません", pos)

    /** obj$name の値 */
    fun access(runtime: CakeRuntime, obj: Any, called: Boolean): Any {

        // <型> を書いていないときは null（namespace のメンバーを先に探すため。emptyList だと Java のメソッドしか探さない）
        val typeArgs = typeArgNodes?.let { evalTypeArgs(it, runtime) }

        val type = if (viaSuper) superType(runtime) else CakeRuntime.memberTypeOf(obj)
        val member = (if (viaSuper) superMember(runtime, type as CakeTypeObject, obj, typeArgs) else null)
            ?: resolveMember(runtime, type, name, typeArgs)
        // trait の let x@Int のような（self を受け取らない）メンバーは、値そのもの
        if (type is CakeTypeObject && type.isProperty(name)) return member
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

    /** super$x を引く型: Cake の親。Java のクラスを直接継承した型なら、その型自身 */
    private fun superType(runtime: CakeRuntime): CakeTypeObject {
        val owner = runtime.scope.find("Self")?.getValue() as? CakeTypeObject
        if (owner == null || !owner.inherits) throw RuntimeException("super は、親のある型の本体の中でのみ使えます")
        if (owner.parentType?.abstracts?.contains(name) == true) throw RuntimeException("Super の $name には実装がありません")
        return owner.parentType?.takeIf { p -> p.hasField(name) || p.hasMember(name) || org.crpth.cake.CakeSeq.Type.defaultFor(p, name) != null } ?: owner
    }

    /** Java の親のメソッドなら、それを（上書きを通さずに）呼ぶ、生成したクラスのメソッド */
    private fun superMember(runtime: CakeRuntime, type: CakeTypeObject, obj: Any, typeArgs: List<org.crpth.cake.type.CakeType>?): Any? {
        val owner = runtime.scope.find("Self")!!.getValue() as CakeTypeObject
        if (type !== owner) return null
        val bridge = superBridgeName(owner.ancestors().count() - 1, name)
        if (obj.javaClass.methods.none { it.name == bridge }) throw RuntimeException("Super に $name はありません")
        return CakeNativeMethod(obj.javaClass, bridge, typeArgs)
    }
}

/** 親の Java のメソッド name をそのまま呼ぶ、生成したクラスのメソッドの名前（depth は継承の深さ）*/
fun superBridgeName(depth: Int, name: String) = "cake\$super$depth\$$name"

/** super（値）。super$m と、super ~ Super.m の形にしたときだけ使え、構文解析で NodeDollar に置き換わる */
class NodeSuper : INode {
    override fun eval(runtime: CakeRuntime): Any = throw RuntimeException("super は super\$m か super ~ Super.m の形で使います")
}