package org.crpth.cake.type

import org.crpth.cake.CakeRuntime
import org.crpth.cake.compile.TypeExpr
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.func.SelfChained
import org.crpth.cake.func.selfChainLength
import org.crpth.cake.node.INode
import org.crpth.cake.node.NodeFunction
import org.crpth.cake.node.NodeMatch

// ============================================================
// Maybe への自動の箱詰め
//   x@Int? のような場所に 10 を渡すと Maybe.Value にする。
//   その場に書いた関数には、let や trait の型から、引数と戻り値の型を写しておく（passTypes）。
//   それ以外の関数の値を Int? -> Int のような型の場所に渡すときは、間に入る関数（BoxingFunction）で包む。
// ============================================================

/** Maybe<T>（T?）を消去した型。Maybe でない値は T に合わせてから包む */
class MaybeType(private val maybe: CakeEnum, private val inner: CakeType) : CakeType by maybe {
    override val label: String get() = if (inner.clazz == Any::class.java) maybe.label else "${maybe.label}<${inner.label}>"
    override fun coerce(v: Any): Any? = when (v) {
        is CakeMaybe -> v
        else -> inner.coerce(v)?.let { BuiltinMaybe.value(it) }
    }
    override fun toString() = label
}

/** 引数か戻り値が Maybe の関数の型。param / result は、包む必要があるときだけ */
class BoxingFnType(private val base: CakeType, private val param: CakeType?, private val result: CakeType?) : CakeType by base {
    override fun coerce(v: Any): Any? = (base.coerce(v) as? CakeFunction)?.let { BoxingFunction(it, param, result) }
}

private class BoxingFunction(private val f: CakeFunction, private val param: CakeType?, private val result: CakeType?) : CakeFunction, SelfChained {
    override val selfChain: Int = selfChainLength(f)
    private fun fit(t: CakeType?, v: Any, what: String): Any = if (t == null) v else t.coerce(v)
        ?: throw RuntimeException("型が合いません: $what は ${t.label} ですが ${CakeRuntime.typeOf(v).label} が渡されました")
    override fun run(arg: Any): Any = fit(result, f.run(fit(param, arg, "関数の引数")), "関数の値")
}

/** 値を渡すときに包む必要があるかもしれない型か（T?、引数か戻り値に T? がある関数）*/
fun TypeExpr.boxes(): Boolean = when (this) {
    is TypeExpr.Name -> path == listOf(BuiltinMaybe.NAME)
    is TypeExpr.Fn -> param.boxes() || result.boxes()
    is TypeExpr.JClass -> false
}

/** その場に書いた関数 f に、型 t の引数と戻り値の型を写す。値としての match は、普通の関数の形にする */
fun passTypes(f: INode, t: TypeExpr): INode {
    if (t !is TypeExpr.Fn || !t.boxes()) return f
    if (f is NodeMatch) return passTypes(f.lambda, t)
    if (f !is NodeFunction) return f
    if (f.paramType == null && !f.isDestructuring && t.param.boxes()) f.paramType = t.param
    val inner = f.block.children.singleOrNull() as? NodeFunction
    if (inner != null && t.result is TypeExpr.Fn) passTypes(inner, t.result)
    else if (t.result.boxes()) f.resultType = t.result
    return f
}

private val simpleNames = setOf("Int", "Double", "String", "Bool", "Long", "Float", "Short", "Byte", "Char")

/** 別の場所（trait）で書いた型。そこでしか見えない名前は _ にする */
fun TypeExpr.portable(): TypeExpr = when (this) {
    is TypeExpr.Name -> when {
        path == listOf(BuiltinMaybe.NAME) -> TypeExpr.Name(path, args.map { it.portable() }, false, pos)
        path.size == 1 && path[0] in simpleNames -> this
        else -> TypeExpr.Name(listOf("_"), emptyList(), false, pos)
    }
    is TypeExpr.Fn -> TypeExpr.Fn(param.portable(), result.portable(), pos)
    is TypeExpr.JClass -> TypeExpr.Name(listOf("_"), emptyList(), false, pos)
}
