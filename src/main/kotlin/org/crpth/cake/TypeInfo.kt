package org.crpth.cake

import org.crpth.cake.compile.TypeExpr
import org.crpth.cake.compile.erase
import org.crpth.cake.compile.typeParamNames
import org.crpth.cake.compile.NodeTypeExpr
import org.crpth.cake.type.CakeEnum
import org.crpth.cake.type.CakeType
import org.crpth.cake.type.CakeTypeObject

/**
 * 型の値の中身。型に合わせて値を読み書きするライブラリ（json.cake など）が、Cake から使う。
 *
 *   kind … "record" "enum" "Seq" "Maybe" "Int" "String" …。何でもよい型は "Dyn"、どれでもない型は "other"
 *   args … 型引数（Seq<Int> の Int）
 */
class TypeInfo private constructor(val kind: String, val label: String, private val type: CakeType?, private val typeArgs: List<TypeInfo>) {

    class Field(val name: String, val type: TypeInfo)
    class Variant(val name: String, val type: TypeInfo)

    /** i 番目の型引数。省略されていれば Dyn */
    fun arg(i: Int): TypeInfo = typeArgs.getOrNull(i) ?: DYN

    /** 値を作るときに渡すフィールド（継承したものは入らない）*/
    val fields: List<Field> by lazy {
        val t = type as? CakeTypeObject ?: return@lazy emptyList()
        val src = t.source?.fields ?: return@lazy t.fields.map { Field(it.name, of(it.type)) }
        val exprs = src.map { (n, node) -> n to (node as NodeTypeExpr).type }
        // 型引数の順は、レコードはフィールドに出てきた順、enum は宣言した順
        val names = t.enumOf?.source?.typeParams ?: exprs.flatMap { it.second.typeParamNames() }.distinct()
        val params: Map<String, TypeInfo> = names.mapIndexed { i, n -> n to arg(i) }.toMap()
        exprs.map { (n, e) -> Field(n, resolve(e, t, params)) }
    }

    val variants: List<Variant> get() = (type as? CakeEnum)?.variants.orEmpty().map { (n, t) -> Variant(n, TypeInfo("record", t.label, t, typeArgs)) }

    /** フィールドの値を順に渡して、値を作る */
    fun make(values: Any): Any {
        val t = type as CakeTypeObject
        t.enumOf?.singletons?.get(t.variantName)?.let { return it }
        return withArgs(t, seqOf(values)!!.toList())
    }

    /** この型が type か（型引数は見ない）*/
    fun same(type: Any): Boolean = this.type != null && (this.type === type || (type as? CakeTypeObject)?.baseOf === this.type)

    override fun toString() = label

    companion object {
        private val DYN = TypeInfo("Dyn", "Dyn", null, emptyList())
        private val SIMPLE = setOf("Int", "Double", "String", "Bool", "Long", "Float", "Short", "Byte", "Char", "Unit")

        private fun withArgs(t: CakeTypeObject, values: List<Any>): Any =
            if (values.isEmpty()) t.run(Unit) else values.fold(t as Any) { f, v -> (f as org.crpth.cake.func.CakeFunction).run(v) }

        @JvmStatic fun of(type: Any): TypeInfo = info(type as? CakeType ?: throw RuntimeException("型ではありません: $type"), emptyList())

        private fun info(t: CakeType, args: List<TypeInfo>): TypeInfo {
            val label = t.label + if (args.isEmpty()) "" else args.joinToString(", ", "<", ">")
            return when {
                t is CakeTypeObject -> TypeInfo(if (t.baseOf != null) "enum" else "record", label, t.baseOf ?: t, args)
                t is CakeEnum -> TypeInfo("enum", label, t, args)
                t.clazz == Any::class.java -> DYN
                t === CakeSeq.Type -> TypeInfo("Seq", "Seq", t, args)
                else -> SIMPLE.firstOrNull { classOfSimple(it) == t.clazz.kotlin.javaObjectType }?.let { TypeInfo(it, it, null, emptyList()) }
                    ?: TypeInfo("other", label, t, args)
            }
        }

        private fun classOfSimple(name: String): Class<*> = when (name) {
            "Int" -> Int::class.javaObjectType
            "Bool" -> Boolean::class.javaObjectType
            "Char" -> Char::class.javaObjectType
            "Unit" -> Unit::class.java
            else -> Class.forName("java.lang.$name")
        }

        private fun resolve(e: TypeExpr, owner: CakeTypeObject, params: Map<String, TypeInfo>): TypeInfo {
            if (e !is TypeExpr.Name) return TypeInfo("other", e.toString(), null, emptyList())
            if (e.isParam) return params[e.path[0]] ?: DYN
            val name = e.path.singleOrNull()
            if (name == "Dyn" || name == "_") return DYN
            if (name in SIMPLE) return TypeInfo(name!!, name, null, emptyList())
            val args = e.args.map { resolve(it, owner, params) }
            if (name == "Seq" || name == "Maybe") return TypeInfo(name, name + args.joinToString(", ", "<", ">"), null, args)
            // 型の名前は、レコードを宣言した場所で探す
            val rt = owner.runtime!!
            val saved = rt.scope
            rt.scope = owner.namespace(rt).scope
            try {
                return info(TypeExpr.Name(e.path, emptyList(), false, e.pos).erase(rt), args)
            } finally {
                rt.scope = saved
            }
        }

        /** レコードの値のフィールドを、名前と値の組 [name, value] の列にする */
        @JvmStatic fun entries(v: Any): Any {
            val o = v as CakeObject
            return CakeSeq(o.type.fields.mapIndexed { i, f -> CakeSeq(listOf(f.name, o.cakeField(i))) })
        }

        @JvmStatic fun isRecord(v: Any): Boolean = v is CakeObject
        @JvmStatic fun isUnit(v: Any): Boolean = v == Unit

        /** enum の値なら、バリアントの名前。そうでなければ空 */
        @JvmStatic fun variantOf(v: Any): String = (v as? CakeObject)?.type?.takeIf { it.enumOf != null }?.variantName ?: ""
    }
}
