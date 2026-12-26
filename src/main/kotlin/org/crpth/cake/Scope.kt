package org.crpth.cake

import org.crpth.cake.type.CakeType

class Scope(val parent: Scope? = null, var prefix: String = "") {

    var tailExited = false

    var returnable = false
    var running = false

    private val vars = mutableMapOf<String, IVariable>()

    fun declare(name: String, v: Variable) {
        if (vars.containsKey(name)) throw RuntimeException("変数が既に宣言されています: $name")
        vars[name] = v
    }

    fun declareOverload(name: String, typeArgs: List<CakeType>, value: ValueTyped) {

        when(val v = vars[name]) {
            null -> {
                vars[name] = VariableOverloaded(mutableMapOf(typeArgs to value))
            }
            is Variable -> throw RuntimeException("オーバーロード変数と通常の変数は同時に宣言できません")
            is VariableOverloaded -> {

                if(typeArgs in v.values)
                    throw RuntimeException("$name<${typeArgs.joinToString { it.label }}> は既に宣言されています")

                v.values[typeArgs] = value

            }
        }

    }

    fun find(name: String): IVariable? = vars[name] ?: parent?.find(name)

    fun findLocal(name: String): IVariable? = vars[name]

    fun returnTarget(): Scope? {
        var s: Scope? = this
        while (s != null) {
            if (s.returnable) return s
            s = s.parent
        }
        return null
    }

    fun localNames(): Set<String> = vars.keys

}