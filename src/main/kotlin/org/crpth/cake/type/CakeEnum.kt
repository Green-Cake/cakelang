package org.crpth.cake.type

import org.crpth.cake.CakeField
import org.crpth.cake.CakeNamespace
import org.crpth.cake.CakeObject
import org.crpth.cake.CakeRuntime
import org.crpth.cake.Scope
import org.crpth.cake.Variable
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.node.NodeEnum

/**
 * enum { Value[value@T!] { … }  Null }
 *   フィールドのあるバリアント … レコードの型（Maybe.Value は構築子）
 *   フィールドのないバリアント … ただ1つの値（Maybe.Null）
 * 値は型としても使える: (v, Maybe) ~ is、let v@Maybe: …
 */
class CakeEnum(declScope: Scope, val source: NodeEnum) : CakeType {

    override var name: String? = null
        set(value) {
            field = value
            variants.forEach { (n, t) -> t.name = (value ?: "<enum>") + "." + n }
            base?.name = value
        }

    /** バリアントの型（宣言した順）*/
    val variants = LinkedHashMap<String, CakeTypeObject>()
    /** フィールドのないバリアントの値 */
    val singletons = HashMap<String, CakeObject>()

    private val ns = CakeNamespace({ name ?: "<enum>" }, declScope, self = this)

    override fun namespace(runtime: CakeRuntime) = ns

    /** 共通のメンバーを持つ型（すべてのバリアントの親）。メンバーがなければ null */
    var base: CakeTypeObject? = null
        private set

    fun setBase(t: CakeTypeObject) {
        base = t
        t.name = name
        ns.parentNs = t.namespace(t.runtime!!) // E.m
    }

    fun addVariant(variant: String, t: CakeTypeObject) {
        t.enumOf = this
        t.variantName = variant
        t.name = (name ?: "<enum>") + "." + variant
        variants[variant] = t
        val member: Any = if (t.fields.isEmpty()) {
            // ただ1つの値も、バリアントのクラス（コンパイル版では sealed interface を実装したクラス）で作る
            val src = t.source
            val obj = if (src != null) org.crpth.cake.compile.RecordClasses.instantiate(t, src.fields, src.fields, emptyList()) else org.crpth.cake.PlainObject(t, emptyList())
            obj.also { singletons[variant] = it }
        } else t
        ns.scope.declare(variant, Variable(false, CakeRuntime.typeOf(member), member))
    }

    override val clazz: Class<*> get() = CakeEnum::class.java
    override val label: String get() = name ?: "enum"
    override val fields: List<CakeField> get() = emptyList()
    override fun hasField(fieldName: String) = false
    override fun getter(fieldName: String): CakeFunction = throw RuntimeException("$label にフィールドはありません")

    override fun coerce(v: Any): Any? = if ((v as? CakeObject)?.type?.enumOf === this) v else null

    override fun assignableFrom(type: CakeType) = type === this || (type is CakeTypeObject && type.enumOf === this)

    override fun toString() = label
}
