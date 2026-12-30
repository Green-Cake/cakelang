package org.crpth.cake.node

import org.crpth.cake.CakeObject
import org.crpth.cake.CakeRuntime
import org.crpth.cake.PlainObject
import org.crpth.cake.values
import org.crpth.cake.compile.RecordClasses
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.type.CakeType

/**
 * [title: "x", n: 1] / R[title: "x"]
 *   レコードを受け取り、書いたフィールドだけを置き換えたコピーを返す関数: r ~ [title: "x"]
 *   型 R を書くと、R でない値はエラーにする
 */
class NodeCopy(val type: INode?, val fields: List<Pair<String, INode>>) : INode {

    override fun eval(runtime: CakeRuntime): Any {
        val t = type?.evalAt(runtime)
        val vs = fields.map { it.second.evalAt(runtime) }
        return copyFunction(t, vs)
    }

    fun copyFunction(typeValue: Any?, values: List<Any>): CakeFunction = object : CakeFunction {
        override fun run(arg: Any): Any = copyRecord(arg, typeValue, fields.map { it.first }, values)
    }
}

/** [look$bins: 5] の look の値: 元の look の値に、入れ子のコピーを当てる */
class NodeNestedCopy(val copy: NodeCopy) : INode {
    override fun eval(runtime: CakeRuntime): Any = NestedCopy(copy.eval(runtime) as CakeFunction)
}

/** copyRecord の values に入れる印。新しい値の代わりに、元のフィールドの値から計算する */
class NestedCopy(val change: CakeFunction)

/** レコード r の、names のフィールドを values に置き換えたコピー。値は宣言と同じ規則で検査・変換する */
fun copyRecord(r: Any, typeValue: Any?, names: List<String>, values: List<Any>): Any {
    if (typeValue != null) {
        val t = typeValue as? CakeType ?: throw RuntimeException("[フィールド: 値] の前には型が必要です: $typeValue")
        t.coerce(r) ?: throw RuntimeException("${t.label} の値が必要です（渡された値: ${CakeRuntime.typeOf(r).label}）")
    }
    val o = r as? CakeObject
        ?: throw RuntimeException("[フィールド: 値] でコピーできるのはレコードだけです（渡された値: ${CakeRuntime.typeOf(r).label}）")
    val t = o.type
    val vs = ArrayList<Any>(o.values)
    names.forEachIndexed { i, name ->
        val k = t.fields.indexOfFirst { it.name == name }
        if (k < 0) throw RuntimeException("${t.label} にフィールド '$name' はありません")
        val v = values[i]
        vs[k] = coerceField(t, k, if (v is NestedCopy) v.change.run(vs[k]) else v)
    }
    val src = t.source ?: return PlainObject(t, vs)
    return RecordClasses.instantiate(t, src.fields, src.fields, vs)
}

/** 型 t の k 番目のフィールドに入れる値（型が合わなければエラー）*/
fun coerceField(t: org.crpth.cake.type.CakeTypeObject, k: Int, v: Any): Any = t.fields[k].type.coerce(v)
    ?: throw RuntimeException("型が合いません: ${t.label}.${t.fields[k].name} は ${t.fields[k].type.label} です")
