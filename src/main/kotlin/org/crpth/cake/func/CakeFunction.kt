package org.crpth.cake.func

import org.crpth.cake.Scope
import org.crpth.cake.node.ReturnSignal
import org.crpth.cake.type.BuiltinResult
import org.crpth.cake.type.ResultGuard

interface CakeFunction {

    fun run(arg: Any = Unit): Any

    fun runTail(arg: Any = Unit): Any = run(arg)

}

fun trampoline(first: Any): Any {
    var r = first
    var popped: ArrayList<Scope>? = null
    var boxes: LinkedHashSet<(Any) -> Any>? = null // 抜けた関数の戻り値の Maybe への箱詰め
    fun result(v: Any): Any = boxes?.reversed()?.fold(v) { x, b -> b(x) } ?: v
    try {
        while (r is TailCall) {
            val p = r.popped
            if (p != null) {
                if (popped == null) popped = ArrayList()
                popped.add(p)
            }
            r.box?.let { b -> (boxes ?: LinkedHashSet<(Any) -> Any>().also { boxes = it }).add(b) }
            r = r.fn.runTail(r.arg)
        }
        return result(r)
    } catch (e: ReturnSignal) {
        // 末尾呼び出しで抜け済みの関数宛ての return は、この呼び出し全体の結果になる
        if (popped?.any { it === e.target } == true) return result(e.value)
        throw e
    } catch (e: Exception) {
        // 戻り値の型が Result の関数を抜けた後の例外: その関数の Error にし、それより外側の関数の箱詰めをする
        val bs = boxes?.toList().orEmpty()
        val i = bs.indexOfLast { it is ResultGuard }
        if (i < 0) throw e
        return bs.take(i + 1).foldRight(BuiltinResult.failure(e)) { b, x -> b(x) }
    } finally {
        popped?.forEach { it.tailExited = false }
    }
}

abstract class TailForwarder : CakeFunction, TailCapable {
    final override fun run(arg: Any): Any = trampoline(runTail(arg))
    abstract override fun runTail(arg: Any): Any
}

fun tailFunc(f: (Any?) -> Any): CakeFunction = object : TailForwarder() {
    override fun runTail(arg: Any): Any = f(arg)
}

fun CakeFunction.run(arg: Any?) = this.run(arg ?: Unit)
