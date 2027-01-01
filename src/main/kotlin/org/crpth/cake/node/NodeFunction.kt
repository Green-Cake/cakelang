package org.crpth.cake.node

import org.crpth.cake.func.CakeClosure
import org.crpth.cake.CakeRuntime
import org.crpth.cake.compile.TypeExpr
import org.crpth.cake.func.CakeArgument

// 関数本体は呼び出しごとに新しいスコープを作り、親は定義時のスコープにする
class NodeFunction(
    val block: NodeBlock,
    val param: CakeArgument = CakeArgument.Void,
    paramType: TypeExpr? = null,   // { x@Int | … } の型注釈
) : INode {

    /** 引数の型注釈。書いていなくても、let や trait の型の Maybe が写される（passTypes）*/
    var paramType: TypeExpr? = paramType

    /** 戻り値を Maybe に包む必要があるとき、その型（passTypes）*/
    var resultType: TypeExpr? = null

    /** trait Box を実装した型かもしれない、引数と戻り値の型（passTypes）。違うと分かれば null にする */
    var boxParam: TypeExpr? = null
    var boxResult: TypeExpr? = null


    /** 引数に inline が付いている（受け取った関数を、その場で実行するか、実行しない）*/
    var inline = false

    /** 書いた引数の数（{ x, y | … } なら 2。{ x | { y | … } } は 1）*/
    var arity = 1

    init { (block.children.lastOrNull() as? NodeCall)?.tail = true }

    /** 引数の名前。暗黙の it と分割代入の引数では null */
    val paramName: String? get() = (param as? CakeArgument.Single)?.name

    /** { (a, b) | … } のように、引数を分割代入する関数か */
    val isDestructuring: Boolean get() = param is CakeArgument.Destructuring

    override fun eval(runtime: CakeRuntime) = CakeClosure(this, runtime, runtime.scope)
}
