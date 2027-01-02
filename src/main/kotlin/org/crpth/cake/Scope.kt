package org.crpth.cake

import org.crpth.cake.func.TailExit
import org.crpth.cake.type.CakeType

class Scope(val parent: Scope? = null, var prefix: String = "") {

    /** 末尾呼び出しを返して抜けた関数のスコープなら、その続きを実行している trampoline の目印 */
    var tailExit: TailExit? = null

    var returnable = false
    var running = false

    private val vars = mutableMapOf<String, IVariable>()

    /** 宣言し直せない名前。null なら、どの名前も宣言し直せない（ふつうのプログラム）*/
    var fixed: Set<String>? = null
        private set

    /** 今ある名前のほかは、宣言し直せるようにする（CakeSession のファイル直下）*/
    fun fixNames() { fixed = vars.keys.toSet() }

    /** 1回だけ宣言し直せる組み込みの名前（Result と try）*/
    var weak: MutableSet<String>? = null

    private fun replaceable(name: String) = weak?.remove(name) == true || fixed?.let { name !in it } == true

    fun declare(name: String, v: Variable) {
        if (vars.containsKey(name) && !replaceable(name)) throw RuntimeException("変数が既に宣言されています: $name")
        vars[name] = v
    }

    fun declareOverload(name: String, typeArgs: List<CakeType>, value: ValueTyped) {

        when(val v = vars[name]) {
            null -> {
                vars[name] = VariableOverloaded(typeArgs, value)
            }
            is Variable -> {
                if (!replaceable(name)) throw RuntimeException("オーバーロード変数と通常の変数は同時に宣言できません")
                vars[name] = VariableOverloaded(typeArgs, value)
            }
            is VariableOverloaded -> {

                if(typeArgs in v.values && !replaceable(name))
                    throw RuntimeException("$name<${typeArgs.joinToString { it.label }}> は既に宣言されています")

                v.put(typeArgs, value)

            }
        }

    }

    /** ほかのスコープの変数を、そのまま置く */
    fun adopt(name: String, v: IVariable) { vars[name] = v }

    fun remove(name: String) { vars.remove(name) }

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