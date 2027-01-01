package org.crpth.cake.compile

import org.crpth.cake.func.CakeArgument
import org.crpth.cake.node.*

/**
 * 呼び出しの引数のうち、その場で実行する（か、実行しない）関数を受け取るもの。
 * partial なら、まだ引数が足りず、渡した関数を持ったままの関数が値になる。
 * unknown なら、呼ぶ関数の型が分からない
 */
class InlineArgs(val allowed: List<Boolean>, val partial: Boolean, val unknown: Boolean)

/**
 * 外側の関数へ戻る return を書いた { … } と、inline の引数が、あとで呼ばれる所へ出ていかないことを調べる。
 * 使えるのは、次の所だけ:
 *   ・そのまま呼ぶ（unit ~ f）
 *   ・if、for、try、$each など、その場で実行する組み込みの関数か、inline の引数に渡す
 */
class InlineCheck(private val calls: Map<INode, InlineArgs>, private val report: (INode, String) -> Unit) {

    private enum class Ret { NONE, OK, LOST, UNKNOWN }

    /** names … 見えている inline の引数。値が false なら、あとで呼ばれうる関数の中にいるので使えない */
    private class Ctx(val names: Map<String, Boolean>, val ret: Ret) {
        fun lost(unknown: Boolean = false) = Ctx(names.mapValues { false }, if (ret == Ret.OK) (if (unknown) Ret.UNKNOWN else Ret.LOST) else ret)
        fun without(xs: List<String>) = if (xs.none { it in names }) this else Ctx(names - xs.toSet(), ret)
    }

    fun check(root: INode) = walk(root, Ctx(emptyMap(), Ret.NONE), false)

    /** ok … 関数を置いても、あとで呼ばれることのない所か */
    private fun walk(n: INode, c: Ctx, ok: Boolean) {
        when (n) {
            is NodeBlock -> {
                var cur = c
                for ((i, x) in n.children.withIndex()) {
                    val names = when (x) {
                        is NodeVarDecl -> listOf(x.name)
                        is NodeDestructure -> x.names.map { it.removePrefix("_") }
                        is NodePatternDecl -> x.pattern.names()
                        else -> emptyList()
                    }
                    walk(x, cur, ok && i == n.children.size - 1)
                    cur = cur.without(names)
                }
            }
            is NodeReturn -> {
                if (c.ret == Ret.LOST) report(n, "この return は外側の関数へ戻りますが、囲んでいる { … } は、あとで呼ばれるかもしれません。" +
                    "return を書けるのは、if や for のようにその場で実行する関数か、inline の引数に渡す { … } の中だけです")
                if (c.ret == Ret.UNKNOWN) report(n, "この return は外側の関数へ戻りますが、囲んでいる { … } を渡す関数の型が分からないので、その場で実行されるか決まりません。" +
                    "引数などに型注釈を書いてください")
                n.value?.let { walk(it, c, false) }
            }
            is NodeVar -> {
                when (c.names[n.name]) {
                    null -> {}
                    false -> report(n, "inline の引数 ${n.name} は、あとで呼ばれるかもしれない関数の中では使えません")
                    true -> if (!ok) report(n, "inline の引数 ${n.name} は、そのまま呼ぶか、ほかの inline の引数に渡すことしかできません")
                }
                n.typeArgs.orEmpty().forEach { walk(it, c, false) }
            }
            is NodeFunction -> function(n, c, ok, n.arity)
            is NodeCall -> call(n, c, ok)
            // 型の本体のメンバーは、あとで呼ばれる
            is NodeRecordType, is NodeTrait, is NodeEnum, is NodeImpl, is NodeNamespace ->
                CakeLinker.children(n).forEach { walk(it, c.lost(), false) }
            else -> CakeLinker.children(n).forEach { walk(it, c, false) }
        }
    }

    /** 関数リテラル（や値としての match）を、型の分からない関数に渡している */
    private var toUnknown = false

    /** left … まとめて書いた引数 { x, y | … } の残りの数。1 になるまでは、内側の関数も同じ 1 つの関数とみなす */
    private fun function(f: NodeFunction, c0: Ctx, ok: Boolean, left: Int) {
        val c = if (ok) c0 else c0.lost(toUnknown)
        toUnknown = false
        val names = when (val p = f.param) {
            is CakeArgument.Single -> listOf(p.name)
            is CakeArgument.Destructuring -> p.names.map { it.removePrefix("_") }
            CakeArgument.Void -> listOf("it")
        }
        val inner = Ctx(
            c.names - names.toSet() + (if (f.inline) names.associateWith { true } else emptyMap()),
            if (f.param is CakeArgument.Void) c.ret else Ret.OK,
        )
        val next = f.block.children.singleOrNull() as? NodeFunction
        if (left > 1 && next != null) function(next, inner, true, left - 1)
        else walk(f.block, inner, false)
    }

    private fun call(n: NodeCall, c: Ctx, ok: Boolean) {
        val m = n.target as? NodeMatch
        if (m != null && n.args.size == 1) { // v ~ match { … }
            walk(n.args[0], c, false)
            for ((p, body, guard) in m.arms) {
                val inner = c.without(p.names())
                guard?.let { walk(it, inner, false) }
                walk(body, inner, ok)
            }
            return
        }
        val info = calls[n]
        walk(n.target, c, true)
        n.args.forEachIndexed { i, a ->
            val allowed = info != null && info.allowed.getOrElse(i) { false } && (ok || !info.partial)
            toUnknown = !allowed && info?.unknown == true && a is NodeFunction
            walk(a, c, allowed)
            toUnknown = false
        }
    }
}
