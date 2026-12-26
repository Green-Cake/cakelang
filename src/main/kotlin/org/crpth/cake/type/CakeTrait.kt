package org.crpth.cake.type

import org.crpth.cake.CakeField
import org.crpth.cake.CakeNamespace
import org.crpth.cake.CakeRuntime
import org.crpth.cake.Scope
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.node.NodeTrait

/**
 * trait { let m@型 … ; let d: 既定の実装 … }
 *   abstracts … 実装する型が impl let で必ず書くメンバー
 *   defaults  … 既定の実装（trait の namespace にある）。実装する型が書かなければ、その型の namespace に写される
 * 値は型としても使える: (x, IPrintable) ~ is、let x@IPrintable: …
 */
open class CakeTrait(
    private val runtime: CakeRuntime,
    declScope: Scope,
    val source: NodeTrait,
) : CakeType {

    override var name: String? = null

    private val ns = CakeNamespace({ name ?: "<trait>" }, declScope, self = this)

    override fun namespace(runtime: CakeRuntime) = ns

    val abstracts: List<String> get() = source.abstracts.map { it.first }
    open val defaults: List<String> get() = source.defaultNames
    val memberNames: Set<String> get() = (abstracts + defaults).toSet()
    /** self を受け取らないメンバー（let x@Int）の名前 */
    val properties: Set<String> = source.abstracts.filter { org.crpth.cake.node.isTraitProperty(it.second) }.map { it.first }.toSet()

    override val clazz: Class<*> get() = CakeTrait::class.java
    override val label: String get() = name ?: "trait"
    override val fields: List<CakeField> get() = emptyList()
    override fun hasField(fieldName: String) = false
    override fun getter(fieldName: String): CakeFunction = throw RuntimeException("$label にフィールドはありません")

    /** この trait を実装した型の値なら受け取る */
    override fun coerce(v: Any): Any? {
        val t = CakeRuntime.typeOf(v) as? CakeTypeObject ?: return null
        t.namespace(runtime).find(runtime, "Self") // 型の本体（@trait { … } を含む）を初期化させる
        return if (this in t.traits) v else null
    }

    override fun assignableFrom(type: CakeType): Boolean {
        if (type === this) return true
        if (type !is CakeTypeObject) return false
        type.namespace(runtime).find(runtime, "Self") // 型の本体を初期化させる
        return this in type.traits
    }

    override fun toString() = label
}
