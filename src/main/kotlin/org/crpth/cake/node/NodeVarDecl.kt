package org.crpth.cake.node

import org.crpth.cake.type.WrapperTypeObject
import org.crpth.cake.CakeRuntime
import org.crpth.cake.ValueTyped
import org.crpth.cake.Variable
import org.crpth.cake.compile.TypeExpr
import org.crpth.cake.compile.typeParamNames
import org.crpth.cake.type.CakeTypeObject
import org.crpth.cake.type.passTypes
import org.crpth.cake.type.portable

/**
 * let name<型引数…>@型: 値
 *   typeArgs … オーバーロードの型引数（let f<Int>: …）
 *   typeAnn  … 静的な型注釈（let f@Int -> Int: …）。実行時は消去した型で値を検査する
 */
class NodeVarDecl(
    val name: String,
    val mutable: Boolean,
    val typeArgs: List<INode>,
    init: INode,
    val typeAnn: TypeExpr? = null,
    /** その場に書いた関数か（引数と戻り値の Maybe は、関数の方で包む）*/
    val literal: Boolean = init is NodeFunction || init is NodeMatch,
) : INode {

    /** @Sub<R, V> { impl let sub: … } から作ったものなら、その trait の名前 */
    var operator: String? = null

    var init: INode = if (typeAnn == null) init else passTypes(init, typeAnn)
        private set

    init {
        // { inline f | … } の印を、書いた型のほうにも付ける
        var t = typeAnn
        var f = (this.init as? NodeFunction)
        var left = f?.arity ?: 0
        while (t is TypeExpr.Fn && f != null) {
            if (f.inline) t.inline = true
            t = t.result
            f = if (--left > 0) f.block.children.singleOrNull() as? NodeFunction else null
        }
    }

    /** trait の型 t のメンバーの実装として、その場に書いた関数に型を写す */
    fun implementing(t: TypeExpr) { if (typeAnn == null) init = passTypes(init, t.portable()) }

    /** 値としての match を、普通の関数の形にする（戻り値を包めるように）*/
    fun matchAsFunction() { (init as? NodeMatch)?.let { init = it.lambda } }

    /** 型注釈を消去した型 */
    fun declaredType(runtime: CakeRuntime): org.crpth.cake.type.CakeType? {
        val t = typeAnn ?: return null
        return if (literal && t is TypeExpr.Fn) CakeRuntime.FunctionType else org.crpth.cake.compile.TypeCache.erase(t, runtime)
    }

    /** @Trait { impl let … } の impl（trait のメンバーの実装）*/
    var impl = false

    /** 型注釈の T! の名前（この let の型引数） */
    val typeParams: List<String> = typeAnn?.typeParamNames() ?: emptyList()

    override fun eval(runtime: CakeRuntime): Any = declare(runtime, init.evalAt(runtime))

    /** 計算済みの値 raw で宣言する（コンパイル済みのコードからも使う）*/
    fun declare(runtime: CakeRuntime, raw: Any): Any {
        val annType = declaredType(runtime)
        val v = if (annType == null) raw else annType.coerce(raw) ?: throw RuntimeException(
            "型が合いません: $name は ${annType.label} ですが ${CakeRuntime.typeOf(raw).label} が渡されました"
        )

        when (v) {
            is CakeTypeObject -> v.name = runtime.scope.prefix + name
            is WrapperTypeObject -> v.name = runtime.scope.prefix + name
            is org.crpth.cake.type.CakeTrait -> v.name = runtime.scope.prefix + name
            is org.crpth.cake.type.CakeEnum -> v.name = runtime.scope.prefix + name
        }

        if(typeArgs.isEmpty())
            runtime.scope.declare(name, Variable(mutable, annType ?: if (mutable) CakeRuntime.varTypeOf(v) else CakeRuntime.typeOf(v), v))
        else
            runtime.scope.declareOverload(name, evalTypeArgs(typeArgs, runtime), ValueTyped(annType ?: CakeRuntime.typeOf(v), v))

        return v
    }

}
