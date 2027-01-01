package org.crpth.cake.node

import org.crpth.cake.CakeField
import org.crpth.cake.CakeRuntime
import org.crpth.cake.JavaInherit
import org.crpth.cake.compile.TypeExpr
import org.crpth.cake.type.Boxes
import org.crpth.cake.type.CakeType
import org.crpth.cake.type.CakeEnum
import org.crpth.cake.type.CakeTypeObject

/**
 * [name@型, impl<Trait> name@型] { 本体 }
 *   impls … trait のメンバーを実装するフィールド: (trait を指す式, フィールド名)
 *   implArgs … impls の trait に付けた型引数（impl<Box<Int>> の Int）。型検査だけが使う
 */
class NodeRecordType(
    val fields: List<Pair<String, INode>>,
    val body: INode? = null,
    val impls: List<Pair<INode, String>> = emptyList(),
    val implArgs: List<List<TypeExpr>> = emptyList(),
    /** <- U[式, …] */
    val parent: ParentRef? = null,
) : INode {

    /** 本体で trait Box を実装しているか（本体をコンパイル済みのものに差し替えるときは、元のものを写す）*/
    var boxes: Boolean = (body as? NodeBlock)?.children.orEmpty().any { it is NodeImpl && (it.trait as? NodeVar)?.name == Boxes.TRAIT }

    /** 本体に @Sub<R, V> { … } のように書いた演算子の trait の名前（boxes と同じく、差し替えるときは写す）*/
    var operators: Set<String> = (body as? NodeBlock)?.children.orEmpty().mapNotNull { (it as? NodeVarDecl)?.operator }.toSet()

    override fun eval(runtime: CakeRuntime): Any = make(runtime, null)

    private fun make(runtime: CakeRuntime, enumBase: CakeTypeObject?): CakeTypeObject {
        val own = fields.map { (name, typeNode) ->
            val t = typeNode.evalAt(runtime)
            CakeField(name, t as? CakeType
                ?: throw RuntimeException("フィールド '$name' の型指定が型ではありません: $t"))
        }
        return prepare(if (parent == null) CakeTypeObject(own, runtime.scope, this, parentType = enumBase) else inherit(own, parent, runtime), runtime)
    }

    /** 本体を、型の namespace が初めて使われたときに実行するように加える */
    private fun prepare(type: CakeTypeObject, runtime: CakeRuntime): CakeTypeObject {
        type.runtime = runtime
        if (boxes) runtime.boxTypes[fields] = type.baseOf ?: type
        val ns = type.namespace(runtime)
        val written = body == null || body is NodeBlock // コンパイル済みなら、型検査が済んでいる
        val inherits = type.inherits
        if (written && inherits) ns.add(NodeInheritPrepare(type))
        if (body != null) ns.add(body)
        if (impls.isNotEmpty()) ns.add(NodeFieldImpls(impls).also { it.pos = pos }) // 本体のあとに
        if (type.parentType?.baseOf != null) ns.add(NodeVariantCheck(type).also { it.pos = pos })
        if (written && (inherits || (body as? NodeBlock)?.children.orEmpty().any { it is NodeImpl })) ns.add(NodeInheritCheck(type).also { it.pos = pos })
        return type
    }

    /** enum のバリアントの型。base … enum の共通のメンバーを持つ型 */
    fun variantOf(runtime: CakeRuntime, base: CakeTypeObject?): CakeTypeObject =
        object : INode {
            override fun eval(runtime: CakeRuntime): Any = make(runtime, base)
        }.also { it.pos = pos }.evalAt(runtime) as CakeTypeObject

    /** enum の共通のメンバーを持つ型 */
    fun enumBase(runtime: CakeRuntime, e: CakeEnum, abstracts: List<NodeAbstractMember>): CakeTypeObject {
        val type = CakeTypeObject(emptyList(), runtime.scope, this, baseOf = e)
        for (a in abstracts) type.declareAbstract(a.name, a.type, type.namespace(runtime).scope)
        return prepare(type, runtime)
    }

    private fun inherit(own: List<CakeField>, p: ParentRef, runtime: CakeRuntime): CakeTypeObject {
        val t = p.type.evalAt(runtime)
        val java = JavaInherit.classOfType(t)
        val type = when {
            java != null -> {
                JavaInherit.extendError(java)?.let { throw RuntimeException(it) }
                CakeTypeObject(own, runtime.scope, this, own.size, null, java)
            }
            t is CakeTypeObject && t.enumOf == null -> {
                if (p.args.size != t.ownCount) throw RuntimeException("${t.label} のフィールドは ${t.ownCount} 個ですが、引数が ${p.args.size} 個あります")
                for (f in own) sharedFieldError(f.name, t.label, t.fields.indexOfFirst { it.name == f.name }, p.args)?.let { throw RuntimeException(it) }
                for (f in own) t.fields.firstOrNull { it.name == f.name }?.let { g ->
                    if (g.type.label != f.type.label && g.type.clazz != Any::class.java)
                        throw RuntimeException("フィールド ${f.name} の型が、親の ${t.label} と違います（${t.label}: ${g.type.label}、実際: ${f.type.label}）")
                }
                CakeTypeObject(own + t.fields.filter { f -> own.none { it.name == f.name } }, runtime.scope, this, own.size, t)
            }
            else -> throw RuntimeException("<- の後には、レコード型か Java のクラスが必要です: $t")
        }
        if (!p.compiled) type.superArgs = p.fn.evalAt(runtime)
        return type
    }

}

/**
 * <- U[式, …]
 *   fn … 自分のフィールドの値を順に受け取り、args を計算して SuperArgs にする関数
 *   compiled … fn はコンパイル済みのコードが作って、あとから渡す
 */
class ParentRef(val type: INode, val typeArgs: List<TypeExpr>, val args: List<INode>, val fn: NodeFunction, val compiled: Boolean = false) {
    fun compiled() = ParentRef(type, typeArgs, args, fn, true)
}

/** 自分のフィールド name が、親の index 番目のフィールド（なければ -1）と同じ名前のときの検査 */
fun sharedFieldError(name: String, parent: String, index: Int, args: List<INode>): String? = when {
    index < 0 -> null
    index >= args.size -> "フィールド $name は、$parent が継承したフィールドと名前が重複しています"
    (args[index] as? NodeVar)?.takeIf { it.typeArgs == null }?.name != name ->
        "フィールド $name は親の $parent と同じ1つのフィールドになるので、$parent の $name には $name をそのまま渡してください"
    else -> null
}

/** 本体の前に: 上書きする関数に、親のメンバーの型の Maybe を写す */
private class NodeInheritPrepare(private val type: CakeTypeObject) : INode {
    override fun eval(runtime: CakeRuntime): Any {
        for (d in JavaInherit.directDecls(type.source!!.body)) if (d.impl) type.parentType?.let { p ->
            p.initialize()
            p.ancestors().firstNotNullOfOrNull { a ->
                val written = JavaInherit.directDecls(a.source?.body) +
                    (a.source?.body as? NodeBlock)?.children.orEmpty().filterIsInstance<NodeImpl>().flatMap { it.body.children.filterIsInstance<NodeVarDecl>() }
                written.firstOrNull { it.name == d.name }?.typeAnn ?: a.memberTypes[d.name]
            }?.let { d.implementing(it) }
        }
        return Unit
    }
}

/** enum のメンバー name（値のない let か、@Trait に書かなかったもの）は、バリアントが実装する */
fun CakeTypeObject.declareAbstract(name: String, type: TypeExpr, scope: org.crpth.cake.Scope) {
    abstracts += name
    memberTypes[name] = type
    if (isTraitProperty(type)) { properties += name; return }
    // E.m と、本体の中の m は、値のバリアントの実装を呼ぶ
    val n = selfChainOfType(type)
    if (n >= 1) VirtualMember(null, this, name, n).let { scope.declare(name, org.crpth.cake.Variable(false, CakeRuntime.typeOf(it), it)) }
}

/** enum のバリアントの本体の後に: enum の値のない let をすべて実装したか調べ、let x@Int? のような値を Maybe に包む */
private class NodeVariantCheck(private val type: CakeTypeObject) : INode {
    override fun eval(runtime: CakeRuntime): Any {
        val base = type.parentType!!
        base.initialize()
        val scope = runtime.scope
        for (a in base.abstracts) if (scope.findLocal(a) == null && a !in type.traitMembers)
            throw RuntimeException("${type.label}: ${base.label} の $a が実装されていません")
        boxProperties(runtime, scope, base.memberTypes.filterKeys { it in base.properties })
        return Unit
    }
}

/** 本体の中の @Eq */
fun NodeBlock.eqBlock(): INode? = children.firstOrNull { it is NodeImpl && (it.trait as? NodeVar)?.name == "Eq" }

/** 本体の後に: 上書きと、Java のメソッドの実装を検査する */
private class NodeInheritCheck(private val type: CakeTypeObject) : INode {
    override fun eval(runtime: CakeRuntime): Any {
        val body = (type.source!!.body as? NodeBlock)?.children.orEmpty()
        val decls = body.filterIsInstance<NodeVarDecl>() + body.filterIsInstance<NodeImpl>().flatMap { it.body.children.filterIsInstance<NodeVarDecl>() }
        val p = type.parentType
        val javaNames = type.javaBase?.let { c -> JavaInherit.methods(c).map { it.name }.toSet() }.orEmpty()
        val parent = p?.label ?: type.javaParent?.simpleName
        for (d in decls) if (!d.impl && (p?.hasMember(d.name) == true || d.name in javaNames)) throw RuntimeException("${d.name} は $parent のメンバーなので impl を付けてください")
        for (f in type.fields.take(type.ownCount)) if (p?.hasMember(f.name) == true && !(f.name in p.abstracts && type.source.impls.any { it.second == f.name })) throw RuntimeException("フィールド ${f.name} は、$parent のメンバーと名前が重複しています")
        JavaInherit.planFor(type).error?.let { throw RuntimeException(it.second) }
        // Eq だけで Hash がない（型検査の warnNoHash と同じ）
        fun CakeTypeObject.has(trait: String) = traits.any { it.source.operators && it.simpleName == trait }
        if (type.has("Eq")) {
            p?.initialize()
            if (type.ancestors().none { it.has("Hash") }) runtime.warn(Operators.NO_HASH, (type.source.body as? NodeBlock)?.eqBlock()?.pos ?: type.source.pos)
        }
        return Unit
    }
}