package org.crpth.cake.node

import org.crpth.cake.CakeRuntime
import org.crpth.cake.JavaInherit
import org.crpth.cake.Scope
import org.crpth.cake.Variable
import org.crpth.cake.compile.HasChildren
import org.crpth.cake.compile.TypeExpr
import org.crpth.cake.type.CakeTrait
import org.crpth.cake.type.CakeTypeObject
import org.crpth.cake.type.boxes
import org.crpth.cake.type.portable
import org.crpth.cake.compile.erase
import org.crpth.cake.compile.substParams

/** trait { let m@型（実装する型が書く）… let d: 既定の実装 … }。typeParams は let Box<T!> の T */
class NodeTrait(
    val abstracts: List<Pair<String, TypeExpr>>,
    val body: INode,
    /** 既定の実装の名前（本体の let）。本体をコンパイル済みのものに差し替えるときは元のものを渡す */
    val defaultNames: List<String> = (body as? NodeBlock)?.children?.filterIsInstance<NodeVarDecl>()?.map { it.name }.orEmpty(),
    val typeParams: List<String> = emptyList(),
) : INode, HasChildren {

    /** operators.cake の trait（Add など）か。+ や * から呼ばれる */
    var operators = false
    /** boxing.cake の trait Box か。? と、自動で包む処理から呼ばれる */
    var box = false

    fun withTypeParams(ps: List<String>) = NodeTrait(abstracts, body, defaultNames, ps).also { it.pos = pos; it.operators = operators; it.box = box }

    /** メンバーの型。型引数を args に置き換える（省略したときはそのまま）*/
    fun memberTypes(args: List<TypeExpr>): Map<String, TypeExpr> {
        val map = typeParams.zip(args).toMap()
        return abstracts.associate { (m, t) -> m to t.substParams(map) }
    }

    override val children: List<INode> get() = listOf(body)

    override fun eval(runtime: CakeRuntime): Any =
        CakeTrait(runtime, runtime.scope, this).also { it.namespace(runtime).add(body) }
}

/**
 * 型の本体の中の @Trait { impl let m: … }
 *   本体の宣言はそのまま型の namespace に入る。そのあと検査し、書かれていない既定の実装を写して、
 *   型が trait を実装したことを記録する。args は @Box<Int> の型引数
 */
class NodeImpl(val trait: INode, val body: NodeBlock, val args: List<TypeExpr> = emptyList()) : INode, HasChildren {

    /** @AutoHash から作った Hash の実装か */
    var auto = false

    override val children: List<INode> get() = listOf(trait, body)

    override fun eval(runtime: CakeRuntime): Any {
        val t = trait.evalAt(runtime)
        val types = (t as? CakeTrait)?.source?.memberTypes(args).orEmpty()
        for (d in body.children) if (d is NodeVarDecl && d.impl) types[d.name]?.let { d.implementing(it) }
        body.evalAt(runtime)
        return implementTrait(runtime, runtime.scope, t, this)
    }
}

/** @Trait { … } の本体を実行したあとの処理（インタプリタとコンパイル済みのコードで共通）*/
fun implementTrait(runtime: CakeRuntime, scope: Scope, traitValue: Any, node: NodeImpl): Any {
    JavaInherit.classOfType(traitValue)?.let { c ->
        // Java の interface: 実装するメソッドは、値のクラスを作るときに決める
        JavaInherit.implementError(c)?.let { throw RuntimeException(it) }
        val self = selfType(scope) ?: throw RuntimeException("@${c.simpleName} { … } は型の本体の中でのみ使えます")
        self.javaIfaces += c
        return Unit
    }
    val t = traitValue as? CakeTrait ?: throw RuntimeException("@ の後には trait が必要です: $traitValue")
    val self = selfType(scope) ?: throw RuntimeException("@${t.label} { … } は型の本体の中でのみ使えます")
    val decls = node.body.children.filterIsInstance<NodeVarDecl>()
    self.parentType?.takeIf { it.implements(t) }?.let { p ->
        throw RuntimeException("${p.label} がすでに ${t.label} を実装しているので、@${t.label} を付けずに、本体に impl let を直接書いてください")
    }
    val byField = fieldsFor(runtime, scope, self, t)
    for (d in decls) {
        if (d.impl && d.name !in t.memberNames) throw RuntimeException("${t.label} に ${d.name} はありません")
        if (!d.impl && d.name in t.memberNames) throw RuntimeException("${d.name} は ${t.label} のメンバーなので impl を付けてください")
        if (d.impl && d.name in byField) throw RuntimeException("${t.label} の ${d.name} は、フィールドで実装済みです")
    }
    registerTrait(runtime, scope, self, t, byField, node.args)
    return Unit
}

/** フィールドの impl<Trait>: 本体のあとに実行し、本体の @Trait で登録していない trait を登録する */
class NodeFieldImpls(private val impls: List<Pair<INode, String>>) : INode {
    override fun eval(runtime: CakeRuntime): Any {
        val scope = runtime.scope
        val self = selfType(scope)!!
        for ((node, _) in impls) {
            val t = node.evalAt(runtime) as? CakeTrait ?: throw RuntimeException("impl<…> には trait が必要です")
            if (t !in self.traits) registerTrait(runtime, scope, self, t, fieldsFor(runtime, scope, self, t))
        }
        return Unit
    }
}

private fun selfType(scope: Scope): CakeTypeObject? =
    scope.findLocal("Self")?.getValue().let { (it as? org.crpth.cake.type.CakeEnum)?.base ?: it as? CakeTypeObject }

/** 型 self が、trait t のメンバーを実装しているフィールドの名前 */
private fun fieldsFor(runtime: CakeRuntime, scope: Scope, self: CakeTypeObject, t: CakeTrait): Set<String> {
    val impls = self.source?.impls.orEmpty()
    if (impls.isEmpty()) return emptySet()
    val saved = runtime.scope
    runtime.scope = scope
    try {
        return impls.filter { (node, name) ->
            (node.evalAt(runtime) === t).also { same ->
                if (same && name !in t.memberNames) throw RuntimeException("${t.label} に $name はありません")
            }
        }.map { it.second }.toSet()
    } finally {
        runtime.scope = saved
    }
}

/** 実装がそろっているか調べ、既定の実装を写し、型が trait を実装したことを記録する */
private fun registerTrait(runtime: CakeRuntime, scope: Scope, self: CakeTypeObject, t: CakeTrait, byField: Set<String>, args: List<TypeExpr> = emptyList()) {
    for (a in t.abstracts) {
        if (a in byField || scope.findLocal(a) != null || self.hasAbstract(a) || self.parentType?.hasMember(a) == true) continue
        if (self.baseOf == null) throw RuntimeException("${t.label} の $a が実装されていません")
        self.declareAbstract(a, t.source.memberTypes(args).getValue(a), scope) // enum: 書かなかったメンバーは、バリアントが実装する
    }
    if (t !is org.crpth.cake.type.SeqTrait) for (d in t.defaults) { // Seq の既定の実装は、使うときに Seq から引く
        if (d in byField || scope.findLocal(d) != null || self.parentType?.hasMember(d) == true) continue
        val v = t.namespace(runtime).get(runtime, d)
        scope.declare(d, Variable(false, CakeRuntime.typeOf(v), v))
    }
    boxProperties(runtime, scope, t.source.memberTypes(args).filterKeys { it in t.properties && it !in byField })
    self.traits += t
    self.properties += t.properties - byField
    for (m in t.memberNames) {
        if (m in byField) self.traitMembers[m] = self.getter(m)
        else scope.findLocal(m)?.let { self.traitMembers[m] = it.getValue() }
    }
    self.memberTypes += t.source.memberTypes(args)
}

private fun CakeTypeObject.hasAbstract(name: String) = name in abstracts

/** let x@Int? のようなメンバーの値を Maybe に包む */
fun boxProperties(runtime: CakeRuntime, scope: Scope, types: Map<String, TypeExpr>) {
    for ((m, te) in types) if (te.boxes()) (scope.findLocal(m) as? Variable)?.let { v ->
        val saved = runtime.scope
        runtime.scope = scope
        try {
            val ty = te.portable().erase(runtime)
            v.value = ty.coerce(v.value) ?: throw RuntimeException("型が合いません: $m は ${ty.label} です")
        } finally { runtime.scope = saved }
    }
}

/** 値のないメンバーの型の、self（最後の Self）までの引数の数。Self を受け取らなければ 0 */
fun selfChainOfType(type: TypeExpr): Int {
    var t = type
    var k = 0
    var last = 0
    while (t is TypeExpr.Fn) {
        k++
        val p = t.param
        if (p is TypeExpr.Name && p.path == listOf("Self")) last = k
        t = t.result
    }
    return last
}

/** trait の let m@型 が、self を受け取らないメンバー（let x@Int など。t$x は値そのもの）か */
fun isTraitProperty(type: TypeExpr): Boolean {
    var t = type
    while (t is TypeExpr.Fn) {
        val p = t.param
        if (p is TypeExpr.Name && p.path == listOf("Self")) return false
        t = t.result
    }
    return true
}

/** trait の中の let m@型（値なし）。構文解析の途中でだけ使う */
class NodeAbstractMember(val name: String, val type: TypeExpr) : INode {
    override fun eval(runtime: CakeRuntime): Any = throw RuntimeException("trait の外では値のない let は書けません")
}
