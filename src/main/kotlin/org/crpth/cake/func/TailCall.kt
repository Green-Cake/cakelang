package org.crpth.cake.func

import org.crpth.cake.Scope

/** trampoline 1 回分の目印。終わると active が false になる。スコープの側から指すので、抜けたスコープを溜めない */
class TailExit { var active = true }

class TailCall(val fn: CakeFunction, val arg: Any) {
    var popped: Scope? = null   // この呼び出しを返して抜けた関数のスコープ
    var box: ((Any) -> Any)? = null // 抜けた関数の戻り値の型が Maybe なら、結果を包む関数
}

