package org.crpth.cake

import org.crpth.cake.func.CakeFunction

class CachedFunction(val f: CakeFunction) : CakeFunction {

    var value: Any? = null

    // 最初の呼び出しで一度だけ計算する（run { } と書くと、この run(arg) 自身が呼ばれて止まらなくなる）
    override fun run(arg: Any): Any = value ?: f.run(Unit).also { value = it }

}