package org.crpth.cake.func

import org.crpth.cake.Scope

class TailCall(val fn: CakeFunction, val arg: Any) {
    var popped: Scope? = null   // この呼び出しを返して抜けた関数のスコープ
    var box: ((Any) -> Any)? = null // 抜けた関数の戻り値の型が Maybe なら、結果を包む関数
}

