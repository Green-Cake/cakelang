package org.crpth.cake.node

import org.crpth.cake.CakeObject
import org.crpth.cake.func.CakeFunction

/**
 * + - * / を自分の型で使うための trait（operators.cake）の規則。
 * 型検査（CakeTypeChecker.operator）と同じ順に調べること。
 *
 *   a + b → Add（b ~ a$add）      a - b → Sub    a * b → Mul    a / b → Div
 *     右辺や結果の型が違うときは @Sub<右辺, 結果>。メンバー sub のオーバーロードになり、右辺の値の型で選ぶ
 *   -a    → Neg（a$neg）
 *   a = b → Eq（b ~ a$eq。なければフィールドどうしを比べる）。Java の equals にもなる
 *   hashCode → Hash（a$hash）
 *   a < b など → Ord（b ~ a$compare が負か）。sort、min、max と、Java の Comparable にもなる
 *   a * 数、数 * a → Scale（数 ~ a$scale）    a / 数 → Scale（数 ~ a$unscale）
 */
object Operators {

    /** ファイルの名前。@Add { … } などと書いたファイルでは、自動で use する */
    const val FILE = "operators"

    /** 演算子の trait と、そのメンバー */
    val MEMBERS = mapOf("Add" to "add", "Sub" to "sub", "Mul" to "mul", "Div" to "div", "Neg" to "neg", "Scale" to "scale", "Show" to "show", "Eq" to "eq", "Hash" to "hash", "At" to "at", "Ord" to "compare")

    /** @Ord を書いた型の本体に、パーサーが足す Java の Comparable の実装 */
    const val ORD = "Ord"
    const val COMPARABLE = "java.lang.Comparable"
    const val COMPARABLE_BODY = "impl let compareTo: { o, self | o ~ self\$compare }"

    /** @AutoHash: パーサーが、autoHash を呼ぶ Hash の実装に直す */
    const val AUTO_HASH = "AutoHash"
    const val AUTO_HASH_BODY = "impl let hash: { self | (self, Self) ~ org.crpth.cake.node.Operators.autoHash }"

    const val NO_HASH = "Eq を実装していますが、Hash がありません。@Hash { impl let hash: … } か @AutoHash を足してください（ないと hashCode がどの値も 0 になり、distinct や HashMap が遅くなります）"
    val BINARY = mapOf("+" to "Add", "-" to "Sub", "*" to "Mul", "/" to "Div")

    /** 値 v の型が trait を実装しているか */
    private fun implements(v: Any, trait: String): Boolean =
        v is CakeObject && v.type.ancestors().any { t -> t.initialize(); t.traits.any { it.source.operators && it.simpleName == trait } }

    /** 引数 args を渡して、self のメンバーを呼ぶ */
    fun member(self: Any, member: String, vararg args: Any): Any = call(self, member, *args)

    private fun call(self: Any, member: String, vararg args: Any): Any {
        var f = (self as CakeObject).type.traitMember(member)
        for (a in args) f = (f as CakeFunction).run(a)
        return (f as CakeFunction).run(self)
    }

    /** l op r を計算する。使えなければエラー */
    fun binary(op: String, l: Any, r: Any, node: AbsNodeBinaryOp): Any {
        if (op == "-" && l == 0 && node.left is NodeConst && implements(r, "Neg")) return call(r, "neg") // -a は 0 - a と読んでいる
        if (op == "*" && r is Number && implements(l, "Scale")) return call(l, "scale", r.toDouble())
        if (op == "*" && l is Number && implements(r, "Scale")) return call(r, "scale", l.toDouble())
        if (op == "/" && r is Number && implements(l, "Scale")) return call(l, "unscale", r.toDouble())
        val trait = BINARY[op]
        if (trait != null && l is CakeObject && r is CakeObject && implements(l, trait)) return call(l, MEMBERS[trait]!!, r)
        if (trait != null && l is CakeObject && mixed(l, trait)) {
            val member = MEMBERS[trait]!!
            val f = resolveMember(l.type.runtime!!, l.type, member, null) as CakeFunction
            return org.crpth.cake.func.BoundSelf(f, 1, l).run(r)
        }
        throw RuntimeException("$op に使えない値です: $l と $r")
    }

    /** 値 v の型の本体に @Sub<R, V> { … } のように書いてあるか */
    private fun mixed(v: CakeObject, trait: String): Boolean = v.type.ancestors().any { trait in it.source?.operators.orEmpty() }

    /** Eq を実装した型の値 l と、r が等しいか。実装していなければ null */
    fun equal(l: Any, r: Any?): Boolean? =
        if (l !is CakeObject || !implements(l, "Eq")) null
        else r is CakeObject && implements(r, "Eq") && (l.type.isA(r.type) || r.type.isA(l.type) || sameEnum(l, r, "Eq")) && call(l, "eq", r) == true

    /** 同じ enum の値で、enum の本体に trait の実装があるか（違うバリアントどうしも、その eq などで比べる）*/
    private fun sameEnum(l: CakeObject, r: CakeObject, trait: String): Boolean =
        l.type.enumOf != null && l.type.enumOf === r.type.enumOf && l.type.enumOf!!.base?.traits?.any { it.source.operators && it.simpleName == trait } == true

    /** Ord を実装した型の値 l と r の大小（負、0、正）。実装していないか、比べられない型どうしなら null */
    fun compare(l: Any, r: Any): Int? {
        if (l !is CakeObject || r !is CakeObject || !implements(l, ORD) || !implements(r, ORD)) return null
        if (!l.type.isA(r.type) && !r.type.isA(l.type) && !sameEnum(l, r, ORD) && !sameParent(l, r)) return null
        return call(l, "compare", r).let { it as? Int ?: throw RuntimeException("${l.type.label} の compare は Int を返してください: $it") }
    }

    /** Ord を実装した同じ親から継承した型どうしか */
    private fun sameParent(l: CakeObject, r: CakeObject): Boolean {
        val up = r.type.ancestors().toSet()
        return l.type.ancestors().any { t -> t in up && t.traits.any { it.source.operators && it.simpleName == ORD } }
    }

    /** Hash を実装した型の値のハッシュ値。Eq だけなら、等しい値で違う数にならないように 0。どちらもなければ null */
    fun hash(v: CakeObject): Int? = when {
        implements(v, "Hash") -> call(v, "hash").let { it as? Int ?: throw RuntimeException("${v.type.label} の hash は Int を返してください: $it") }
        implements(v, "Eq") -> 0
        else -> null
    }

    /** @AutoHash の中身: @AutoHash を書いた型 type のフィールドだけを使う（継承した型の値が、親の値と等しいこともあるため）*/
    @JvmStatic fun autoHash(v: Any, type: Any): Int {
        val fields = (v as CakeObject).type.fields
        if (type is org.crpth.cake.type.CakeEnum) // enum の本体の @AutoHash: バリアントの名前と、そのすべてのフィールド
            return fields.indices.fold(v.type.variantName.hashCode()) { h, i -> 31 * h + hashOf(v.cakeField(i)) }
        return (type as org.crpth.cake.type.CakeTypeObject).fields.fold(1) { h, f -> 31 * h + hashOf(v.cakeField(fields.indexOfFirst { it.name == f.name })) }
    }

    /** = で等しい値どうしが同じ数になるハッシュ値（1 と 1.0、0.0 と -0.0 は等しい）。Seq は要素から計算する */
    internal fun hashOf(v: Any?): Int = when (v) {
        is Number -> if (v is Int || v is Long || v is Short || v is Byte || v is Float || v is Double) (v.toDouble() + 0.0).hashCode() else v.hashCode()
        is CakeObject -> v.hashCode()
        is org.crpth.cake.ISeq -> v.fold(1) { h, x -> 31 * h + hashOf(x) }
        is IntProgression -> v.fold(1) { h, x -> 31 * h + hashOf(x) }
        else -> v.hashCode()
    }

    fun adds(l: Any) = implements(l, "Add")

    /** l#r を計算する。At を実装した型なら、その at の値。使えなければ null */
    fun at(l: Any, r: Any): Any? = if (implements(l, "At")) call(l, "at", r) else null

    /** Dict のキーのハッシュ値。0 以上 2^30 未満にして、下の桁もよく混ぜる */
    @JvmStatic fun keyHash(v: Any): Int { val h = hashOf(v) * -1640531527; return (h xor (h ushr 15)) and 0x3fffffff }

    /** Show を実装した型の値の文字列。実装していなければ null */
    fun show(v: CakeObject): String? = if (implements(v, "Show")) call(v, "show").toString() else null
}

/** 行列の記法 [| … |] の規則。行列は matrix.cake の Matrix（フィールドは rows、cols、values の順）*/
object Matrices {

    const val TYPE = "Matrix"
    const val HINT = "行列の記法 [| … |] を使うには use `matrix` が必要です"

    /** v が行列で、大きさが合うか（rows、cols が負なら、大きさは問わない）*/
    @JvmStatic fun matches(v: Any, type: Any, rows: Int, cols: Int): Boolean {
        val t = type as? org.crpth.cake.type.CakeTypeObject ?: throw RuntimeException(HINT)
        if (v !is CakeObject || !v.type.isA(t)) return false
        return (rows < 0 || v.cakeField(0) == rows) && (cols < 0 || v.cakeField(1) == cols)
    }

    /** 大きさのパターンなら行数か列数、要素のパターンなら（行ごとに数えて）i 番目の要素 */
    @JvmStatic fun slot(v: Any, size: Boolean, i: Int): Any =
        if (size) (v as CakeObject).cakeField(i) else ((v as CakeObject).cakeField(2) as org.crpth.cake.ISeq).at(i)
}
