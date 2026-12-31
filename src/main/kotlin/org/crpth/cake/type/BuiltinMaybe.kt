package org.crpth.cake.type

import org.crpth.cake.CakeParser
import org.crpth.cake.CakeRuntime
import org.crpth.cake.Variable
import org.crpth.cake.compile.CakeRecord
import org.crpth.cake.compile.RecordClasses
import org.crpth.cake.func.TailCall
import org.crpth.cake.node.NodeEnum
import org.crpth.cake.node.NodeRecordType
import org.crpth.cake.node.NodeVarDecl

/**
 * 組み込みの enum Maybe:
 *
 *   let Maybe<T!>: enum {
 *       Value[value@T!]
 *       Null
 *   }
 *
 * バリアントの値は、Kotlin で書いたクラス（sealed interface CakeMaybe を実装した MaybeValue / MaybeNull）。
 * 型 T? は Maybe<T>。型が Maybe の場所（引数、宣言、代入、フィールド、戻り値）に Maybe でない値を渡すと、自動で Value に包む（box）。
 * l ? r は、l が Maybe.Value なら value を取り出し（r は計算しない）、Maybe.Null なら r を計算する。
 */
object BuiltinMaybe {
    const val NAME = "Maybe"

    val node: NodeEnum = run {
        val decl = CakeParser("let $NAME<T!>: enum {\n    Value[value@T!]\n    Null\n}\n", "<builtin $NAME>").parse().children.single() as NodeVarDecl
        decl.init as NodeEnum
    }
    val valueNode: NodeRecordType get() = node.variants[0].second
    val nullNode: NodeRecordType get() = node.variants[1].second

    init {
        // レコードを作るときは、生成したクラスではなく Kotlin のクラスを使う（実行時にクラスを作らない）
        synchronized(RecordClasses) {
            RecordClasses.preset[valueNode.fields] = { t, vs, _, _ -> MaybeValue(t, vs[0]) }
            RecordClasses.preset[nullNode.fields] = { t, _, _, _ -> MaybeNull(t) }
        }
    }

    private lateinit var current: CakeEnum
    private val valueType get() = current.variants["Value"]!!
    val nullValue: Any get() = current.singletons["Null"]!!

    fun value(v: Any): Any = MaybeValue(valueType, v)

    /** v があれば Maybe.Value、null なら Maybe.Null */
    fun of(v: Any?): Any = if (v == null) nullValue else value(v)

    /** Maybe.Value なら中身、それ以外はそのまま */
    fun unwrap(v: Any): Any = if (v is MaybeValue) v.f0 else v

    /** else のない if の値。すでに Maybe なら包まない。末尾呼び出しなら、その結果を包む */
    fun boxResult(v: Any): Any = when (v) {
        is CakeMaybe -> v
        is TailCall -> { if (v.box == null) v.box = boxer; v }
        else -> value(v)
    }
    private val boxer: (Any) -> Any = { box(it) }

    /** Maybe でない値を包む。inner が数の型なら、その型に広げる */
    fun box(v: Any, inner: Class<*>? = null): Any = when (v) {
        is CakeMaybe -> v
        else -> value(inner?.let { widen(v, it) } ?: v)
    }

    /** ランタイムのルートスコープに Maybe を置く */
    fun install(runtime: CakeRuntime) {
        val e = node.evalAt0(runtime) as CakeEnum
        e.name = NAME
        current = e
        runtime.scope.declare(NAME, variable())
        Boxes.members(runtime, e)
    }

    fun variable() = Variable(false, CakeRuntime.typeOf(current), current)

    private fun NodeEnum.evalAt0(runtime: CakeRuntime): Any = eval(runtime)
}

/** 組み込みの Maybe の値（JVM では sealed interface）*/
sealed interface CakeMaybe

class MaybeValue(type: CakeTypeObject, @JvmField val f0: Any) : CakeRecord(type), CakeMaybe {
    override fun cakeField(i: Int): Any = if (i == 0) f0 else throw outOfRange(i)
}

class MaybeNull(type: CakeTypeObject) : CakeRecord(type), CakeMaybe {
    override fun cakeField(i: Int): Any = throw outOfRange(i)
}
