package org.crpth.cake.node

import org.crpth.cake.CakeObject
import org.crpth.cake.func.CakeFunction

/**
 * + - * / を自分の型で使うための trait（operators.cake）の規則。
 * 型検査（CakeTypeChecker.operator）と同じ順に調べること。
 *
 *   a + b → Add（b ~ a$add）      a - b → Sub    a * b → Mul    a / b → Div
 *   -a    → Neg（a$neg）
 *   a = b → Eq（b ~ a$eq。なければフィールドどうしを比べる）
 *   a * 数、数 * a → Scale（数 ~ a$scale）    a / 数 → Scale（数 ~ a$unscale）
 */
object Operators {

    /** ファイルの名前。@Add { … } などと書いたファイルでは、自動で use する */
    const val FILE = "operators"

    /** 演算子の trait と、そのメンバー */
    val MEMBERS = mapOf("Add" to "add", "Sub" to "sub", "Mul" to "mul", "Div" to "div", "Neg" to "neg", "Scale" to "scale", "Show" to "show", "Eq" to "eq")
    val BINARY = mapOf("+" to "Add", "-" to "Sub", "*" to "Mul", "/" to "Div")

    /** 値 v の型が trait を実装しているか */
    private fun implements(v: Any, trait: String): Boolean =
        v is CakeObject && v.type.ancestors().any { t -> t.initialize(); t.traits.any { it.source.operators && it.name == trait } }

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
        throw RuntimeException("$op に使えない値です: $l と $r")
    }

    /** Eq を実装した型の値 l と、r が等しいか。実装していなければ null */
    fun equal(l: Any, r: Any): Boolean? =
        if (l !is CakeObject || !implements(l, "Eq")) null
        else r is CakeObject && implements(r, "Eq") && (l.type.isA(r.type) || r.type.isA(l.type)) && call(l, "eq", r) == true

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
