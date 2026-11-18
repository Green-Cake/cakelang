package org.crpth.cake

class Scope(val parent: Scope? = null, var prefix: String = "") {

    var returnable = false
    var running = false

    private val vars = mutableMapOf<String, Variable>()

    fun declare(name: String, v: Variable) {
        if (vars.containsKey(name)) throw RuntimeException("変数が既に宣言されています: $name")
        vars[name] = v
    }

    fun find(name: String): Variable? = vars[name] ?: parent?.find(name)

    fun findLocal(name: String): Variable? = vars[name]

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