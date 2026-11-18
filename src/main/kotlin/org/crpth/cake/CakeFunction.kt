package org.crpth.cake

interface CakeFunction {
    fun run(arg: Any = Unit): Any
}

fun CakeFunction.run(arg: Any?) = this.run(arg ?: Unit)
