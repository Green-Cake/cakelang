package org.crpth.cake.compile

import org.crpth.cake.*
import org.crpth.cake.node.*
import org.crpth.cake.func.*
import org.crpth.cake.type.*
import org.crpth.cake.CakeRuntime.Companion.typeOf
import org.crpth.cake.func.CakeArgument
import org.crpth.cake.type.boxed
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

// ============================================================
// CakeTypeChecker — 実行前にプログラム全体の型を検査する
//
// 型
//   Int Double String Bool Unit       基本の型
//   Seq<T>  Map<K, V>                 組み込みのジェネリックな型
//   A -> B                            関数（右結合。カリー化そのまま）
//   レコード型（[x@Int] で作った型。[first@A!, second@B!] で型引数を持つ）、`java.クラス`、Dyn（検査しない）
//
// 規則
//   ・let / var は、@型 があればその型、なければ初期値から決める。
//   ・型の中に T! と書くと、T はその let の型引数になる（ジェネリックな定義）。
//     let f@Seq<T!> -> U! -> U!: …   本体の中の注釈でも T! で参照する。
//   ・関数の引数は、@型 があればその型、なければ「渡す先が期待する型」から決める。
//     決まらなければエラー（{ … } の暗黙の it だけは、使わなければ Unit）。
//   ・呼び出しでは、関数リテラル以外の引数を先に検査し、関数リテラルは最後に検査する。
//     そのため xs ~ map { x | … } の x は、xs の要素の型になる。
//   ・Int を Double の場所に置けるのは、宣言・代入・レコードのコンストラクタだけ
//     （実行時に値を変換する場所だけ）。
//   ・エラーがあっても、最後まで検査して、まとめて知らせる。エラーのあった式の型は TBroken になる。
//   ・Dyn はどの型とも合う（検査は実行時にまかせる）。Java のメソッドは、
//     <型> を明示しない限り Dyn になる。
// ============================================================

// ---------- 型の表現 ----------

sealed class Ty {
    override fun toString(): String = showTy(this)
}

class TCon(val name: String, val args: List<Ty> = emptyList()) : Ty()
/** inline … 引数の関数を、その場で実行するか、実行しない */
class TFun(val p: Ty, val r: Ty, val inline: Boolean = false) : Ty()
class TMeta(val id: Int) : Ty() { var ref: Ty? = null }
class TParam(val name: String, val id: Int) : Ty()
/** レコード型の定義（型引数を持てる）。fields の型は params を含む */
class TRecordDef(val name: String) {
    var node: NodeRecordType? = null   // 定義したノード（生成したレコードのクラスを引くのに使う）
    val params = ArrayList<TParam>()
    val fields = ArrayList<Pair<String, Ty>>()
    val ns = NsInfo(name)
    val traits = ArrayList<TTraitDef>() // @Trait { … } で実装した trait
    val implDecls = HashMap<String, NodeVarDecl>() // impl let の宣言（trait のメンバー名 → 宣言）
    var enumOf: TEnumDef? = null // enum のバリアントなら、その enum
    var variantName: String? = null
    /** enum の共通のメンバーを持つ型なら、その enum（本体の Self は enum になる）*/
    var baseOf: TEnumDef? = null
    /** baseOf のある型の、バリアントが実装するメンバーと、self を受け取らないメンバー（let x@Int）*/
    val abstracts = LinkedHashSet<String>()
    val properties = HashSet<String>()
    /** この型の値の型（enum の共通の型なら enum）*/
    fun valueTy(args: List<Ty>): Ty = baseOf?.let { TEnum(it, args) } ?: TRec(this, args)
    val entity: TypeEntity get() = baseOf?.let { TypeEntity.Enum(it) } ?: TypeEntity.Record(this)
    fun isPropertyHere(name: String) = name in properties || traits.any { it.isProperty(name) }
    /** impl<Trait> x@型 … trait のメンバーを実装するフィールド */
    val fieldImpls = ArrayList<Pair<TTraitDef, String>>()
    /** 本体の @Trait { … } で実装した trait */
    val blockTraits = ArrayList<TTraitDef>()
    /** 実装した trait の型引数（@Box<Int> の Int。省略すると Dyn）。params を含んでよい */
    val traitArgs = HashMap<TTraitDef, List<Ty>>()
    /** 親や trait の所にエラーがあった。足りないメンバーなどのエラーは、そのせいかもしれないので出さない */
    var incomplete = false
    fun unsure(): Boolean = ancestors().any { it.incomplete }
    fun fieldsFor(t: TTraitDef): Set<String> = fieldImpls.filter { it.first === t }.map { it.second }.toSet()

    // ---- 継承（let T: [...] <- U[...]）----
    /** 自分で宣言したフィールドの数（fields の先頭から。残りは親から継承したもの）*/
    var ownCount = 0
    var parent: TRecordDef? = null
    /** 親の型引数。params を含んでよい */
    var parentArgs: List<Ty> = emptyList()
    var javaParent: Class<*>? = null
    /** 静的に決まった、Java の親のコンストラクタ */
    var javaCtor: java.lang.reflect.Constructor<*>? = null
    /** 本体の @Runnable { … } で実装した Java の interface */
    val javaIfaces = ArrayList<Class<*>>()
    /** Java の親と interface に書いた型引数（@Comparator<String> の String）*/
    val javaArgs = HashMap<Class<*>, List<Ty>>()
    /** Java のメソッドの実装と上書き */
    var javaPlan: JavaInherit.Plan? = null
    var direct: Set<NodeVarDecl> = emptySet()
    val inherits: Boolean get() = parent != null || javaParent != null
    fun ancestors(): Sequence<TRecordDef> = generateSequence(this) { it.parent }
    fun isA(d: TRecordDef): Boolean = ancestors().any { it === d }
    val javaBase: Class<*>? get() = ancestors().firstNotNullOfOrNull { it.javaParent }
    fun javaSupers(): List<Class<*>> = listOfNotNull(javaBase) + ancestors().flatMap { it.javaIfaces }
    /** メンバー name と、それを持つ型（上書きしたものを優先し、なければ親のもの）*/
    fun findMember(name: String): Pair<TRecordDef, Binding>? =
        ancestors().firstNotNullOfOrNull { d -> d.ns.members[name]?.let { d to it } }
}
/** enum の定義。バリアントはレコード型（型引数は enum と共有する）。ns にはバリアントが入る */
class TEnumDef(val name: String) {
    var node: NodeEnum? = null
    val params = ArrayList<TParam>()
    val variants = LinkedHashMap<String, TRecordDef>()
    val ns = NsInfo(name)
    /** 共通のメンバーを持つ型（すべてのバリアントの親）。なければ null */
    var base: TRecordDef? = null
    /** E.m の m */
    fun member(name: String): Binding? = ns.members[name] ?: base?.ns?.members?.get(name)
}
/** enum を型として使ったもの（どのバリアントかは分からない）*/
class TEnum(val def: TEnumDef, val args: List<Ty>) : Ty()
/** trait の定義。abstracts は実装する型が書くメンバーの型（Self は TTrait）、ns は既定の実装も含む */
class TTraitDef(val name: String) {
    var node: NodeTrait? = null
    val params = ArrayList<TParam>() // let Box<T!>: trait の T
    val defaultDecls = HashMap<String, NodeVarDecl>() // 既定の実装の宣言
    val abstracts = LinkedHashMap<String, Ty>()
    val defaults = LinkedHashSet<String>()
    val ns = NsInfo(name)
}
/** trait の型の値への x$m。selfChain は self までの引数の数 */
class TraitCall(val def: TTraitDef, val name: String, val selfChain: Int)

/** trait の、JVM の interface のメソッドにするメンバー（self を最後に受け取るもの）: (名前, self までの引数の数) */
fun TTraitDef.dispatchMembers(): List<Pair<String, Int>> =
    (abstracts.keys + defaults).distinct().mapNotNull { m ->
        if (isProperty(m)) m to 1 // let x@Int: 引数のないメソッド
        else ns.members[m]?.selfChain?.takeIf { it >= 1 }?.let { m to it }
    }

/** self を受け取らないメンバー（let x@Int）か。t$x は値そのもの */
fun TTraitDef.isProperty(m: String): Boolean = m in abstracts && ns.members[m]?.selfChain == 0

/** trait を型として使ったもの（その trait を実装した型の値）。isSelf は、trait の中に書いた Self */
class TTrait(val def: TTraitDef, val args: List<Ty>, val isSelf: Boolean = false) : Ty()
/** レコード型に型引数を与えたもの（Pair<Int, String> など）*/
class TRec(val def: TRecordDef, val args: List<Ty>) : Ty()
class TJava(val clazz: Class<*>) : Ty()
class TTypeValue(val of: TypeEntity) : Ty()
class TNs(val ns: NsInfo) : Ty()
/** 検査しない型。TBroken も is TDyn になる */
open class TDyn private constructor() : Ty() {
    companion object : TDyn()
    /** エラーのあった式の型。どの型とも合うので、1 つの間違いから関係のないエラーが続かない */
    object Broken : TDyn()
}
typealias TBroken = TDyn.Broken

sealed class TypeEntity {
    class Builtin(val name: String) : TypeEntity()
    /** selfArgs は、レコードの本体の Self のときだけ（そのレコード自身の型引数）*/
    class Record(val def: TRecordDef, val selfArgs: List<Ty>? = null) : TypeEntity()
    class Java(val clazz: Class<*>, val ctorParams: List<Ty>?) : TypeEntity()
    /** selfArgs は、trait の中の Self のときだけ（その trait 自身の型引数）*/
    class Trait(val def: TTraitDef, val selfArgs: List<Ty>? = null) : TypeEntity()
    /** selfArgs は、enum の本体の Self のときだけ（その enum 自身の型引数）*/
    class Enum(val def: TEnumDef, val selfArgs: List<Ty>? = null) : TypeEntity()
}

class NsInfo(val name: String) {
    val members: MutableMap<String, Binding> = LinkedHashMap()
}

class Scheme(val params: List<TParam>, val ty: Ty)
class Binding(
    val scheme: Scheme,
    val mutable: Boolean,
    val selfChain: Int = 0,
    val decl: NodeVarDecl? = null,
    val forward: Boolean = false,   // 型注釈のない let の先取り（宣言より前の参照は Dyn）
    val overload: Boolean = false,  // let f<Int>: … のオーバーロード（値は Dyn）
    val cands: MutableList<OverloadCand> = ArrayList(), // オーバーロードの候補（宣言した順）
)

/** オーバーロードの候補: 型引数（key）と、値の型（推論前は null） */
class OverloadCand(val decl: NodeVarDecl, val key: List<Ty>, var scheme: Scheme?)
class FnCtx(val ret: Ty)

/**
 * 静的に決まった Java の呼び出し。
 *   exec     … Method か Constructor
 *   receiver … インスタンスメソッドのレシーバ（static とコンストラクタは null）
 *   args     … 引数（引数なしの static / コンストラクタでは、渡されるダミーの値1つ）
 */
class JavaCall(
    val exec: Executable, val receiver: INode?, val args: List<INode>, val resultType: Ty,
    /** super$m なら、それを書いた型（親のメソッドをそのまま呼ぶ、生成したクラスのメソッドを使う）*/
    val superOf: TRecordDef? = null,
)

/**
 * 値として取り出した Java のメソッド（メソッド参照）。Cake の引数は1つずつ渡す（カリー化）。
 *   STATIC        … T.m（static）。引数のないメソッドは、ダミーの値を1つ受け取る
 *   RECEIVER_LAST … T.m（インスタンス）。引数のあと、最後にレシーバを受け取る
 *   BOUND         … obj$m。レシーバは作るときに決まり、引数を受け取る
 */
enum class RefForm { STATIC, RECEIVER_LAST, BOUND }

class JavaRef(val method: Method, val owner: Class<*>, val form: RefForm, val receiver: INode?) {
    /** Cake の引数の数（BOUND はレシーバも1つに数える） */
    val arity: Int
        get() = when (form) {
            RefForm.STATIC -> maxOf(1, method.parameterCount)
            RefForm.RECEIVER_LAST, RefForm.BOUND -> method.parameterCount + 1
        }
}

/** static フィールド（enum の定数を含む）の参照。owner は参照に使ったクラス */
class JavaField(val field: java.lang.reflect.Field, val owner: Class<*>)

/** obj$field: レコード型の i 番目のフィールド */
class RecordField(val record: NodeRecordType, val index: Int)

/** obj$m: その型の namespace のメンバー（let の宣言）と、self で終わるカリー化の長さ */
class DollarMember(val decl: NodeVarDecl, val selfChain: Int)

/** 静的に決まったメソッド参照への部分適用 */
class JavaPartial(val ref: JavaRef, val args: List<INode>)

class TEnv(
    val parent: TEnv?,
    val vars: MutableMap<String, Binding> = HashMap(),
    val fn: FnCtx? = parent?.fn,
    val typeParams: Map<String, TParam> = parent?.typeParams ?: emptyMap(),
    val prefix: String = parent?.prefix ?: "",
    /** 囲んでいる trait や型の型引数の名前。中の let の型に書いた T! は、let のものではなく trait や型のものを指す */
    val ownerParams: Set<String> = parent?.ownerParams ?: emptySet(),
) {
    fun find(name: String): Binding? = vars[name] ?: parent?.find(name)
}

private val INT = TCon("Int")
private val DOUBLE = TCon("Double")
private val STRING = TCon("String")
private val BOOL = TCon("Bool")
private val UNIT = TCon("Unit")
private val LONG = TCon("Long")
private val FLOAT = TCon("Float")
private val SHORT = TCon("Short")
private val BYTE = TCon("Byte")
private val CHAR = TCon("Char")

/** 組み込みの型の名前 → 値の Java のクラス（箱）*/
private val BUILTIN_CLASS: Map<String, Class<*>> = mapOf(
    "Int" to Integer::class.java, "Double" to java.lang.Double::class.java, "Bool" to java.lang.Boolean::class.java,
    "String" to String::class.java, "Long" to java.lang.Long::class.java, "Float" to java.lang.Float::class.java,
    "Short" to java.lang.Short::class.java, "Byte" to java.lang.Byte::class.java, "Char" to java.lang.Character::class.java,
)

/** 数の型の広さ（計算の結果は広い方の型。Byte と Short は Int として計算する）。数でなければ null */
private fun numRank(t: Ty): Int? = when ((prune(t) as? TCon)?.name) {
    "Int", "Short", "Byte" -> 0
    "Long" -> 1
    "Float" -> 2
    "Double" -> 3
    else -> null
}
private val RANKED = listOf(INT, LONG, FLOAT, DOUBLE)

/** 値を渡すときに、どこまで数を変換するか。NONE … しない、WIDEN … 広げる（宣言・代入・レコード）、JAVA … Double → Float も（Java の引数）*/
private enum class Conv { NONE, WIDEN, JAVA }
private fun seq(t: Ty) = TCon("Seq", listOf(t))

fun prune(t: Ty): Ty {
    var x = t
    while (x is TMeta) x = x.ref ?: return x
    return x
}

fun showTy(t0: Ty): String = when (val t = prune(t0)) {
    is TCon -> if (t.args.isEmpty()) t.name else t.name + t.args.joinToString(", ", "<", ">") { showTy(it) }
    is TFun -> {
        val p = prune(t.p)
        (if (t.inline) "inline " else "") + (if (p is TFun) "(${showTy(p)})" else showTy(p)) + " -> " + showTy(t.r)
    }
    is TMeta -> "?"
    is TParam -> t.name
    is TRec -> if (t.args.isEmpty()) t.def.name else t.def.name + t.args.joinToString(", ", "<", ">") { showTy(it) }
    is TJava -> t.clazz.simpleName
    is TTrait -> if (t.args.isEmpty()) t.def.name else t.def.name + t.args.joinToString(", ", "<", ">") { showTy(it) }
    is TEnum -> if (t.args.isEmpty()) t.def.name else t.def.name + t.args.joinToString(", ", "<", ">") { showTy(it) }
    is TTypeValue -> "型 " + when (val e = t.of) {
        is TypeEntity.Builtin -> e.name
        is TypeEntity.Record -> e.def.name
        is TypeEntity.Java -> e.clazz.simpleName
        is TypeEntity.Trait -> e.def.name
        is TypeEntity.Enum -> e.def.name
    }
    is TNs -> "namespace ${t.ns.name}"
    is TDyn -> "Dyn"
}

private fun isCon(t: Ty, name: String) = prune(t).let { it is TCon && it.name == name }
private fun isNum(t: Ty) = numRank(t) != null

// ============================================================

class CakeTypeChecker(runtimeNames: Set<String>, private val rt: CakeRuntime? = null) {

    private var nextId = 0
    private fun fresh() = TMeta(nextId++)
    private fun param(name: String) = TParam(name, nextId++)

    private val root = TEnv(null)
    private val builtinNs = HashMap<String, NsInfo>()       // Seq や Int に付け足した namespace
    private val javaNs = HashMap<Class<*>, NsInfo>()
    private val ifBinding = Binding(Scheme(emptyList(), TDyn), false)

    private lateinit var program: ProgramAst

    // ---- 検査の結果（コンパイラがプリミティブで持つかを決めるのに使う）----
    val nodeTypes = IdentityHashMap<INode, Ty>()          // 式の型
    val declTypes = IdentityHashMap<NodeVarDecl, Ty>()    // let / var の型
    val paramTypes = IdentityHashMap<NodeFunction, Ty>()  // 関数の引数（it を含む）の型
    val javaCalls = IdentityHashMap<INode, JavaCall>()     // 静的に決まった Java のメソッド・コンストラクタの呼び出し
    val javaRefs = IdentityHashMap<INode, JavaRef>()       // 値として取り出した Java のメソッド（T.m / obj$m）
    val javaPartials = IdentityHashMap<INode, JavaPartial>() // メソッド参照への部分適用
    val javaFields = IdentityHashMap<INode, JavaField>()   // static フィールドと enum の定数（CLASS.NAME）
    val recordFields = IdentityHashMap<INode, RecordField>()   // obj$field（レコードのフィールド）
    val dollarMembers = IdentityHashMap<INode, DollarMember>() // obj$m（namespace のメンバー）
    /** trait の型の値への x$m（JVM の interface のメソッドで呼べる）*/
    val traitCalls = IdentityHashMap<NodeDollar, TraitCall>()
    /** 型の定義のノード → 型検査器の定義 */
    val recordDefs = IdentityHashMap<NodeRecordType, TRecordDef>()
    val traitDefs = IdentityHashMap<NodeTrait, TTraitDef>()
    /** 静的に候補が決まったオーバーロードの呼び出し（target が NodeVar の NodeCall → 候補の宣言）*/
    val overloadCalls = IdentityHashMap<NodeCall, NodeVarDecl>()
    private val checkedFiles = HashSet<String>()
    private val hoisted = IdentityHashMap<INode, Scheme>()
    private var declName: String? = null                    // 宣言中のレコード型の名前
    val enumDefs = IdentityHashMap<NodeEnum, TEnumDef>()
    /** 静的に決まった $x の左辺（0: self、1: it）*/
    val subjectChoice = IdentityHashMap<NodeDollarSubject, Int>()
    /** 静的に決まったパターンのバリアント（コンパイル版は instanceof と getfield で調べる）*/
    val patternVariants = IdentityHashMap<Pattern.Variant, TRecordDef>()
    /** 網羅の検査が静的に済んだ（または要らない）match。実行時には検査しない */
    val matchChecked: MutableSet<NodeMatch> = java.util.Collections.newSetFromMap(IdentityHashMap())
    private var currentSelf: TRecordDef? = null // 本体を検査中のレコード型

    /**
     * エディタの補完と型の表示のために、型注釈のない引数の型も推測する（self は本体の型、ほかは呼び出しで渡した値の型）。
     * 推測した型は外れることもあるので、エラーを調べるときは使わない
     */
    var guessing = false
    private var bodySelf: Ty? = null // 本体を検査中の型の値（trait と enum も）
    private val pendingBodies = ArrayList<Triple<TRecordDef, INode?, TEnv>>()

    // ---- 継承 ----
    /** <- の親として書かれた名前。サブタイプの値が来るかもしれない型を見分ける */
    private val parentNames = HashSet<String>()
    private val subclassed: MutableSet<TRecordDef> = java.util.Collections.newSetFromMap(IdentityHashMap())
    private fun mayHaveSub(d: TRecordDef) = d in subclassed || d.name.substringAfterLast('.') in parentNames
    /** サブタイプが上書きした宣言（obj$m から直接は呼ばない）*/
    private val overridden: MutableSet<NodeVarDecl> = java.util.Collections.newSetFromMap(IdentityHashMap())
    /** 親の引数を SuperArgs にする式 → 引数の検査 */
    private val superArgChecks = IdentityHashMap<INode, (List<INode>, TEnv) -> Unit>()

    /** ユーザーのノード（#( ) や # など）の型規則 */
    companion object {
        /** もう知らせたエラーのせいで、検査を続けられないことを表す */
        private val KNOWN = CakeError("型エラー", null)
        val rules = HashMap<Class<*>, (INode, CakeTypeChecker, TEnv) -> Ty>()
        inline fun <reified T : INode> rule(noinline f: (T, CakeTypeChecker, TEnv) -> Ty) {
            @Suppress("UNCHECKED_CAST")
            rules[T::class.java] = f as (INode, CakeTypeChecker, TEnv) -> Ty
        }
    }

    init {
        for (n in listOf("Int", "Double", "String", "Bool", "Unit", "Dyn", "Seq", "Function", "Type", "Long", "Float", "Short", "Byte", "Char")) {
            root.vars[n] = Binding(Scheme(emptyList(), TTypeValue(TypeEntity.Builtin(n))), false)
        }
        root.vars["_"] = Binding(Scheme(emptyList(), TTypeValue(TypeEntity.Builtin("Dyn"))), false)
        for (n in runtimeNames) {
            if (n in root.vars) continue
            root.vars[n] = when {
                n == "if" -> ifBinding
                else -> runtimeType(n)?.let { Binding(Scheme(emptyList(), it), false) } ?: Binding(builtinScheme(n), false)
            }
        }
    }

    /** 組み込みの enum Maybe の定義 */
    val maybeDef: TEnumDef by lazy {
        val prev = declName
        declName = BuiltinMaybe.NAME
        val tv = try { enumType(BuiltinMaybe.node, root) } finally { declName = prev }
        root.vars[BuiltinMaybe.NAME] = Binding(Scheme(emptyList(), tv), false)
        enumDefs[BuiltinMaybe.node]!!
    }

    /** 組み込みの enum Result の定義 */
    val resultDef: TEnumDef by lazy {
        val prev = declName
        declName = BuiltinResult.NAME
        val tv = try { enumType(BuiltinResult.node, root) } finally { declName = prev }
        root.vars[BuiltinResult.NAME] = Binding(Scheme(emptyList(), tv), false)
        enumDefs[BuiltinResult.node]!!
    }

    /** 組み込みの trait Seq の定義（型としては TCon("Seq")）*/
    private val seqTrait: TTraitDef by lazy {
        TTraitDef(SeqTrait.NAME).also { d ->
            val e = param("T") // @Seq<Int> の Int
            d.params += e
            val it = fn(TTrait(d, listOf(e), isSelf = true), UNIT, TEnum(maybeDef, listOf(e)))
            d.abstracts["iterator"] = it
            d.ns.members["iterator"] = Binding(Scheme(listOf(e), it), false, 1)
        }
    }

    /** @ や impl<…> に書いた値が trait なら、その定義 */
    private fun traitOf(tv: Ty): TTraitDef? = when (val e = (tv as? TTypeValue)?.of) {
        is TypeEntity.Trait -> e.def
        is TypeEntity.Builtin -> if (e.name != SeqTrait.NAME) null else seqTrait.also { d ->
            // 既定の実装の名前（あとから namespace Seq に足したものも含む）
            d.defaults += SeqOps.table.keys + builtinNs["Seq"]?.members?.keys.orEmpty() +
                rt?.let { r -> CakeSeq.Type.namespace(r).scope.localNames() }.orEmpty() - setOf("Self", "iterator")
        }
        else -> null
    }

    /** @Seq を実装したレコードの値か */
    private fun isSeqRec(t: Ty): Boolean = recView(t).let { r -> r != null && r.def.ancestors().any { SeqTrait.isSeqRecord(it.node) } }

    /** Seq として扱える値なら、その要素の型 */
    private fun seqElem(t0: Ty): Ty? = when (val t = prune(t0)) {
        is TCon -> if (t.name == "Seq") t.args[0] else null
        is TJava -> if (isSeqLike(t.clazz)) elemOf(t) else null
        is TRec, is TEnum -> if (isSeqRec(t)) traitView(recView(t)!!, seqTrait).args[0] else null
        else -> null
    }

    /** レコードの型として見たもの。enum なら、共通のメンバーを持つ型（なければ null）*/
    private fun recView(t: Ty): TRec? = when (val x = prune(t)) {
        is TRec -> x
        is TEnum -> x.def.base?.let { TRec(it, x.args) }
        else -> null
    }

    // ---------- Seq の要素の型 ----------

    /** Seq の要素の型にする: enum のバリアントは、その enum として扱う。関数や型そのものは区別しない */
    private fun elemTy(t: Ty): Ty = when (val x = prune(t)) {
        is TFun, is TTypeValue, is TNs -> TDyn
        else -> enumView(x) ?: x
    }

    /** どの値にも当てはまる要素の型（#(1, 2) なら Int）。1つに決まらなければ Dyn（#(1, "a")）*/
    private fun common(ts: List<Ty>): Ty = ts.map { elemTy(it) }.reduceOrNull { a, b -> common(a, b) } ?: TDyn

    private fun common(a0: Ty, b0: Ty): Ty {
        val a = prune(a0)
        val b = prune(b0)
        fun all(x: List<Ty>, y: List<Ty>) = x.indices.map { common(x[it], y[it]) }
        return when {
            a === b -> a
            a is TMeta -> { unify(a, b); prune(b) } // Maybe.Null の中身など、まだ決まっていない型
            b is TMeta -> { unify(b, a); prune(a) }
            a is TCon && b is TCon && a.name == b.name && a.args.size == b.args.size -> if (a.args.isEmpty()) a else TCon(a.name, all(a.args, b.args))
            a is TEnum && b is TEnum && a.def === b.def -> if (a.args.isEmpty()) a else TEnum(a.def, all(a.args, b.args))
            a is TTrait && b is TTrait && a.def === b.def -> if (a.args.isEmpty()) a else TTrait(a.def, all(a.args, b.args))
            a is TRec && b is TRec -> a.def.ancestors().firstOrNull { b.def.isA(it) }?.let { d -> // いちばん近い共通の親
                val x = upcast(a, d)
                if (x.args.isEmpty()) x else TRec(d, all(x.args, upcast(b, d).args))
            } ?: TDyn
            a is TJava && b is TJava && a.clazz == b.clazz -> a
            a is TParam && b is TParam && a.id == b.id -> a
            else -> TDyn
        }
    }

    /** 要素の型が e の Seq に、actual の値を入れてよいか。実行時に Maybe に包む場所ではないので、T? に T は入れられない */
    private fun assignElem(actual: Ty, e: Ty, n: INode?, what: String) {
        val a = prune(actual)
        if (needsBox(a, e))
            err(n, "$what: 型が合いません（期待: ${showTy(e)}、実際: ${showTy(a)}）")
        assign(a, e, n, what)
    }

    private fun fitsElem(actual: Ty, e: Ty, n: INode?): Boolean = probe { assignElem(actual, e, n, "要素") } != null

    /** namespace Seq に、プログラムが自分で書いたメンバーか（組み込みのものより優先する）*/
    private fun ownSeqMember(name: String) = builtinNs["Seq"]?.members?.containsKey(name) == true

    /** xs$m（m は SeqOps の関数か iterator）の型。e は要素の型、self は xs の型 */
    private fun seqMemberTy(name: String, e: Ty, self: Ty): Ty = when (name) {
        "size" -> INT
        "isEmpty" -> BOOL
        "first", "last", "min", "max" -> maybe(e)
        "mean" -> maybe(DOUBLE)
        "sum" -> if (isCon(prune(e), "Int")) INT else TDyn // 空の Seq<Double> の合計は Int の 0
        "reverse", "distinct", "sort", "sortDesc" -> seq(e)
        "iterator" -> fn(TDyn, maybe(e))
        "get" -> fn(INT, maybe(e))
        "contains" -> fn(TDyn, BOOL)
        "indexOf" -> fn(TDyn, INT)
        "take", "takeLast", "drop", "dropLast", "removeAt" -> fn(INT, seq(e))
        "append", "prepend" -> fn(e, seq(e))
        "concat" -> fn(seq(e), seq(e))
        "set" -> fn(INT, e, seq(e))
        "chunked" -> fn(INT, seq(seq(e)))
        "zip" -> fn(seq(TDyn), seq(seq(TDyn)))
        "join" -> fn(TDyn, STRING)
        "fold" -> TDyn
        else -> if (name in callbacks) fn(TDyn, callbackResult(name, e, TDyn, self)) else TDyn
    }

    /** 関数を受け取る Seq の関数の値の型。r は渡した関数の戻り値の型 */
    private fun callbackResult(name: String, e: Ty, r: Ty, self: Ty): Ty = when (name) {
        "map", "mapIndexed" -> seq(elemTy(r))
        "flatMap" -> seq(seqElem(r) ?: TDyn)
        "filter", "sortBy", "sortByDesc" -> seq(e)
        "each" -> self
        "count" -> INT
        "any", "all" -> BOOL
        "find" -> maybe(e)
        "reduce" -> maybe(TDyn)
        else -> TDyn // fold は、途中で型が変わりうる
    }

    /** 文字列の、Kotlin で書いた関数（NativeLibrary）の型 */
    private fun stringMemberTy(name: String): Ty? = when (name) {
        "chars" -> seq(STRING)
        "splitBy" -> fn(TDyn, seq(STRING))
        "padStart", "padEnd" -> fn(INT, STRING)
        "replaceAll" -> fn(TDyn, TDyn, STRING)
        else -> null
    }

    /** (1, 2) ~ seq、xs ~ collect など、要素の型を引数から決める組み込みの関数 */
    private fun seqBuiltin(target: INode, args: List<INode>, env: TEnv, n: NodeCall): Ty? {
        if (target !is NodeVar || !isBuiltin(target, target.name, env)) return null
        val size = args.size
        return when (target.name) {
            "seq" -> {
                val ts = args.map { a -> if (a is NodeFunction) { checkFn(a, TDyn, env); TDyn } else infer(a, env) }
                // Java のコレクション 1 つなら、その中身を並べる（seqOfOne）
                seq(if (ts.size == 1 && mayBeCollection(ts[0])) TDyn else common(ts))
            }
            "collect" -> if (size != 1 || args[0] is NodeFunction) null else infer(args[0], env).let { seq(seqElem(it) ?: elemOf(it)) }
            "take", "takeLast", "drop", "dropLast", "append" -> {
                if (size != 2) return null
                val t = infer(args[1], env)
                val e = seqElem(t) ?: fresh().also { assign(t, seq(it), args[1], "2番目の引数") }
                when {
                    target.name != "append" -> assign(infer(args[0], env), INT, args[0], "1番目の引数")
                    args[0] is NodeFunction -> checkFn(args[0] as NodeFunction, e, env)
                    else -> assignElem(infer(args[0], env), e, args[0], "1番目の引数")
                }
                seq(e)
            }
            "mapIndexed" -> {
                if (size != 2) return null
                val e = elemOf(infer(args[1], env).let { t -> seqElem(t)?.let { seq(it) } ?: t })
                seq(elemTy(checkCallback(args[0], callbacks["mapIndexed"]!!, e, env, n)))
            }
            "produce" -> {
                val f = args.singleOrNull() as? NodeFunction ?: return null
                if (f.block.children.any(CakeLinker::returnsOut)) return null // return unit で終わるもの
                val r = fresh()
                checkFn(f, TFun(INT, r), env)
                val e = enumView(r)?.takeIf { it.def === maybeDef }?.args?.get(0) ?: r // Maybe.Value なら中身を並べる
                seq(prune(e).let { if (it is TMeta || isCon(it, "Unit")) TDyn else elemTy(it) })
            }
            else -> return null
        }.also { nodeTypes[target] = TDyn }
    }

    /** 実行時に java.util.Collection かもしれない Java の型か */
    private fun mayBeCollection(t: Ty): Boolean {
        val c = (prune(t) as? TJava)?.clazz ?: return recView(t)?.def?.javaSupers()?.any { Collection::class.java.isAssignableFrom(it) } == true
        return c.isInterface || c == Any::class.java || Collection::class.java.isAssignableFrom(c)
    }

    /** xs$m（m は SeqOps の関数）。コンパイル版は SeqOps のメソッドを直接呼ぶ */
    val seqMembers = IdentityHashMap<NodeDollar, String>()

    private fun maybe(t: Ty): Ty = TEnum(maybeDef, listOf(t))


    /** 組み込みの Maybe か Result（バリアントの型も含む）なら、その enum の型 */
    private fun builtinBox(t: Ty): TEnum? = enumView(t)?.takeIf { it.def === maybeDef || it.def === resultDef }

    /** 値を包む型（T?、Result<T>、trait Box を実装した型）なら、中身の型 */
    private fun boxInner(t0: Ty): Ty? {
        val t = prune(t0)
        builtinBox(t)?.let { return it.args[0] }
        if (t is TTrait) return if (t.def.node?.box == true) t.args[0] else null
        val r = recView(t) ?: return null
        if (r.def.enumOf != null && t is TRec) return enumView(t)?.let { boxInner(it) }
        return boxTrait(r.def)?.let { traitView(r, it).args[0] }
    }

    private fun boxTrait(d: TRecordDef): TTraitDef? = d.ancestors().firstNotNullOfOrNull { x -> x.traits.firstOrNull { it.node?.box == true } }

    /** 型 a の値を、型 e の場所に渡すときに包むか */
    private fun needsBox(a0: Ty, e0: Ty): Boolean {
        val a = prune(a0)
        val e = prune(e0)
        if (a is TDyn || a is TMeta || e is TTrait || e is TRec && e.def.enumOf != null || boxInner(e) == null) return false
        return when (e) {
            is TEnum -> enumView(a)?.def !== e.def
            is TRec -> !(a is TRec && a.def.isA(e.def))
            else -> false
        }
    }

    private fun result(t: Ty): Ty = TEnum(resultDef, listOf(t))

    private fun isResult(t: Ty?): Boolean = t != null && enumView(t)?.def === resultDef

    /** Java のメソッドの戻り値の型。throws が付いていれば Result */
    private fun returnTy(m: Method): Ty = javaTy(m.returnType).let { if (JavaArgs.throwing(m)) result(it) else it }

    /** 戻り値の型が Result の関数（中で起きた例外を Error にして返す）*/
    val guarded: MutableSet<NodeFunction> = java.util.Collections.newSetFromMap(IdentityHashMap())

    /** 文の値として捨てるとき、失敗した Result かもしれない型か（失敗を見落とさないように、実行時に調べて警告する）*/
    fun mayFail(t0: Ty?): Boolean = when (val t = t0?.let { prune(it) }) {
        null, is TDyn, is TMeta -> true
        is TEnum -> t.def === resultDef || t.def === maybeDef && mayFail(t.args[0])
        is TRec -> t.def.enumOf === resultDef
        else -> false
    }

    /** Maybe か、そのバリアントの型か */
    private fun isMaybe(t: Ty): Boolean = enumView(t)?.def === maybeDef

    /** 関数の値になる式（最後の式、return の値）→ その関数の戻り値の型 */
    private val results = IdentityHashMap<INode, Ty>()

    /** 値を包む型の引数・戻り値の包み方（Boxes）。包む型でなければ null */
    fun boxKind(t0: Ty?): String? {
        val t = t0?.let { prune(it) } ?: return null
        if (t !is TEnum && (t !is TRec || t.def.enumOf != null)) return null
        val e = boxInner(t) ?: return null
        val inner = boxKind(e) ?: (prune(e) as? TCon)?.takeIf { isNum(it) }?.let { "#" + it.name } ?: ""
        return when {
            t is TEnum && t.def === maybeDef -> "M"
            t is TEnum && t.def === resultDef -> "R"
            else -> "U${program.index[recView(t)!!.def.node!!]}:"
        } + inner
    }

    /** 包んでから関数の値にする式。Result は、末尾呼び出しの先の例外も受け止めるので、もともと Result でも印を付ける */
    fun boxSites(): Map<INode, String> = IdentityHashMap<INode, String>().also { out ->
        for ((n, r) in results) if (isResult(r) || nodeTypes[n]?.let { needsBox(it, r) || prune(it) is TDyn || prune(it) is TMeta } != false) boxKind(r)?.let { out[n] = it }
    }

    /** ファイルの直下で宣言した名前（Java への書き出しで使う）*/
    fun global(name: String): Binding? = root.vars[name]

    /** プログラム全体を検査する。エラーがあっても最後まで調べ、見つかったものをまとめて投げる（CakeError.all）*/
    fun check(p: ProgramAst) = checkProgram(p) { checkFiles(it) }

    private inline fun checkProgram(p: ProgramAst, body: (ProgramAst) -> Unit) {
        // Maybe を使う組み込みの型は、Maybe の定義ができてから決める
        if (BuiltinResult.NAME in root.vars) resultDef
        for ((n, t) in listOf("tryInt" to INT, "tryDouble" to DOUBLE)) if (n in root.vars) root.vars[n] = Binding(Scheme(emptyList(), fn(TDyn, maybe(t))), false)
        program = p
        body(p)
        if (errors.isNotEmpty()) {
            val files = errors.map { it.trace.firstOrNull()?.file }.distinct()
            val sorted = errors.sortedWith(compareBy({ files.indexOf(it.trace.firstOrNull()?.file) }, { it.trace.firstOrNull()?.line ?: 0 }, { it.trace.firstOrNull()?.col ?: 0 }))
            throw sorted[0].also { it.others += sorted.drop(1) }
        }
        dollarMembers.entries.removeIf { (n, m) -> m.decl in overridden && !(n as NodeDollar).viaSuper }
    }

    private fun checkFiles(p: ProgramAst): Ty {
        for (n in p.nodes) if (n is NodeRecordType) when (val t = n.parent?.type) {
            is NodeVar -> parentNames += t.name
            is NodeMember -> parentNames += t.name
            else -> {}
        }
        val before = checkedFiles.toSet()
        checkedFiles += p.files[0].key
        val t = checkBlock(p.files[0].ast.children, top)
        val inline = InlineCheck(inlineArgs) { n, message -> soft { err(n, message) } }
        for (f in p.files) if (f.key !in before) inline.check(f.ast)
        return t
    }

    // ---------- 対話モード ----------

    private var top = root // ファイル直下の環境
    private var redeclared: Set<String> = emptySet() // 前の入力にもあって、宣言し直す名前

    private fun hasFunction(n: INode): Boolean = n is NodeFunction || n is NodeMatch || CakeLinker.children(n).any { hasFunction(it) }

    /** 今ある、プログラムで宣言した名前（checkMore で調べたもの）*/
    fun declaredNames(): Set<String> = if (top === root) emptySet() else top.vars.keys.toSet()

    /**
     * 対話モードの 1 回分の入力を、前の入力の宣言が見える所で検査する。最後の文の型を返す。
     * 宣言し直した名前は、前のものを隠す（Repl.nextScope と同じ規則）。エラーがあれば、この型検査はもう使えない
     */
    fun checkMore(p: ProgramAst): Ty {
        val children = p.files[0].ast.children
        val plain = Repl.declared(children)
        val outer = TEnv(root)
        val env = TEnv(outer)
        if (top !== root) for ((n, b) in top.vars) (if (n in plain) outer else env).vars[n] = b
        for (d in children) if (d is NodeVarDecl && d.typeArgs.isNotEmpty()) {
            val old = env.vars.remove(d.name) ?: continue
            if (!old.overload) { outer.vars[d.name] = old; continue }
            val key = probe { d.typeArgs.map { typeFromNode(it, top) } }
            val rest = old.cands.filter { c -> key == null || c.key.size != key.size || !c.key.indices.all { sameKey(c.key[it], key[it]) } }
            if (rest.isNotEmpty()) env.vars[d.name] = Binding(old.scheme, false, overload = true, cands = rest.toMutableList())
        }
        for (d in children) when (d) {
            is NodeNamespace -> if (d.name !in NodeNamespace.BUILTIN && d.name !in plain) root.vars[d.name]?.let { env.vars.putIfAbsent(d.name, it) }
            is NodeVarDecl -> if (d.name in root.vars && d.name !in CakeRuntime.WEAK_NAMES) soft { err(d, "${d.name} は既に宣言されています") }
            else -> {}
        }
        top = env
        redeclared = outer.vars.keys.toSet()
        var t: Ty = UNIT
        return checkProgram(p) { t = checkFiles(it) }.let { t }
    }

    private fun sameKey(a0: Ty, b0: Ty): Boolean {
        val a = prune(a0)
        val b = prune(b0)
        return when (a) {
            is TRec -> b is TRec && a.def === b.def
            is TEnum -> b is TEnum && a.def === b.def
            is TTrait -> b is TTrait && a.def === b.def
            else -> showTy(a) == showTy(b)
        }
    }

    // ---------- エラー ----------
    // err は投げ、infer などの区切りで受け止めて記録し、その式を TBroken として続ける

    private val errors = ArrayList<CakeError>()
    private val reported = HashSet<Pair<SourcePos?, String>>() // 同じ式を 2 度調べることがあるので、同じエラーは 1 度だけ
    /** 0 でなければ、試しに調べている（エラーを記録せずに投げる）*/
    private var probing = 0
    /** TBroken が出てきた回数。Dyn になった式が、エラーのせいかどうかを見分ける */
    private var brokenSeen = 0

    private fun broken(): Ty { brokenSeen++; return TBroken }

    private fun report(e: CakeError) {
        if (probing > 0) throw e
        brokenSeen++
        if (e !== KNOWN && reported.add(e.trace.firstOrNull() to e.reason)) errors += e
    }

    /** もう知らせたエラーのせいで進めない */
    private fun known(): Nothing = throw KNOWN

    /** エラーを記録して、続ける。エラーがあれば false */
    private inline fun soft(body: () -> Unit): Boolean = try { body(); true } catch (e: CakeError) { report(e); false }

    /** エラーになるかを試す。エラーなら null */
    private inline fun <T : Any> probe(body: () -> T?): T? {
        probing++
        return try { body() } catch (_: CakeError) { null } finally { probing-- }
    }

    /** 親や trait の所にエラーのある型の値。できるはずのことができなくても、そのせいかもしれない */
    private fun unsure(t: Ty): Boolean = recView(t)?.def?.unsure() == true || enumView(t)?.def?.base?.incomplete == true

    private fun brokenBinding() = Binding(Scheme(emptyList(), TBroken), true)

    /** エラーになった宣言 n の名前を、使ってもエラーにならないものとして置く */
    private fun patch(n: INode, env: TEnv) {
        fun put(name: String) { if (name.isNotEmpty() && name != "_") env.vars.putIfAbsent(name, brokenBinding()) }
        when (n) {
            is NodeVarDecl -> if (n.typeArgs.isNotEmpty()) {
                val b = env.vars.getOrPut(n.name) { Binding(Scheme(emptyList(), TDyn), false, overload = true) }
                if (b.overload && b.cands.none { it.decl === n }) b.cands += OverloadCand(n, n.typeArgs.map { TBroken }, null)
            } else {
                if (env.vars[n.name]?.let { it.forward && it.decl === n } == true) env.vars.remove(n.name)
                put(n.name)
            }
            is NodeDestructure -> n.names.forEach { put(it.removePrefix("_")) }
            is NodePatternDecl -> n.pattern.names().forEach(::put)
            else -> {}
        }
    }

    private fun err(n: INode?, msg: String): Nothing = throw CakeError("型エラー: $msg", n?.pos)
    private fun errAt(pos: SourcePos?, msg: String): Nothing = throw CakeError("型エラー: $msg", pos)

    private fun expect(actual: Ty, expected: Ty, n: INode?, what: String = "") {
        soft { mustFit(actual, expected, n, what) }
    }

    private fun mustFit(actual: Ty, expected: Ty, n: INode?, what: String) {
        if (!unify(actual, expected)) {
            if (unsure(actual) || unsure(expected)) known()
            err(n, (if (what.isEmpty()) "" else "$what: ") + "型が合いません（期待: ${showTy(expected)}、実際: ${showTy(actual)}）" +
                if (isResult(actual) && !isResult(expected)) "。Result の値は、? か match か \$get で取り出してください" else "")
        }
    }

    /**
     * 代入できるか。Java の型へは、そのサブクラスの値も渡せる（String → CharSequence など）。
     * 実行時に値を変換する場所では、conv に応じて数の型を変換してよい。
     */
    private fun assign(actual: Ty, expected: Ty, n: INode?, what: String = "", conv: Conv = Conv.NONE) {
        soft { mustAssign(actual, expected, n, what, conv) }
    }

    private fun mustAssign(actual: Ty, expected: Ty, n: INode?, what: String, conv: Conv) {
        val e = prune(expected)
        if (!keepsInline(actual, e)) err(n, "${what.ifEmpty { "値" }}: 受け取った関数をその場で実行する（inline の）関数が必要です（期待: ${showTy(e)}、実際: ${showTy(actual)}）")
        if (conv != Conv.NONE) {
            val a = prune(actual)
            val ec = (e as? TCon)?.let { BUILTIN_CLASS[it.name] }
            val ac = (a as? TCon)?.let { BUILTIN_CLASS[it.name] }
            if (ec != null && ac != null && (canWiden(ac, ec) || (conv == Conv.JAVA && a.name == "Double" && e.name == "Float"))) return
            if (isCon(e, "Seq") && a is TJava && (isSeqLike(a.clazz) || Collection::class.java.isAssignableFrom(a.clazz))) return
        }
        if (isCon(e, "Type")) { // 型を値として渡す（Person を Type<T> の場所に渡すと、T は Person）
            val a = prune(actual)
            if (a is TTypeValue && unify(entityTy(a.of), (e as TCon).args[0])) return
        }
        if (e is TFun) { // 型を関数として渡す（xs ~ map java.io.File など）
            val a = prune(actual)
            if (a is TTypeValue) ctorType(a.of)?.let { if (unify(it, e)) return }
        }
        if (e is TTrait && e.def.node?.box == true) builtinBox(actual)?.let { a -> // T? と Result<T> も Box<T>
            if (unify(a.args[0], e.args[0])) return
            err(n, "${what.ifEmpty { "値" }}: 型が合いません（期待: ${showTy(e)}、実際: ${showTy(a)}）")
        }
        if (e is TTrait) {
            val a = recView(actual)
            if (a != null && a.def.ancestors().any { e.def in it.traits }) {
                val impl = traitView(a, e.def)
                if (impl.args.indices.all { unify(impl.args[it], e.args[it]) }) return
                err(n, "${what.ifEmpty { "値" }}: 型が合いません（期待: ${showTy(e)}、${a.def.name} の実装: ${showTy(impl)}）")
            }
            if (a != null && a.def.unsure()) return
            if (a != null) err(n, "${what.ifEmpty { "値" }}: ${a.def.name} は ${e.def.name} を実装していません")
        }
        // Seq は変更できないので、要素の型が合えばよい（Seq<Circle> を Seq<Shape> の場所に渡せる）
        if (isCon(e, "Seq")) {
            val a = prune(actual)
            val ae = if (isCon(a, "Seq") || isSeqRec(a)) seqElem(a) else null
            if (ae != null) {
                if (fitsElem(ae, (e as TCon).args[0], n)) return
                err(n, (if (what.isEmpty()) "" else "$what: ") + "型が合いません（期待: ${showTy(e)}、実際: ${showTy(a)}" + (if (a is TRec) " は ${showTy(seq(ae))}" else "") + "）")
            }
        }
        // Maybe<T> などの場所に T の値: 実行時に包む
        if (needsBox(actual, e)) { assign(actual, boxInner(e)!!, n, what, conv); return }
        if (e is TEnum) {
            val a = prune(actual)
            if (a is TRec && a.def.enumOf === e.def) {
                if (a.args.indices.all { unify(a.args[it], e.args[it]) }) return
            }
        }
        if (e is TRec) { // 親の型の場所に、継承した型の値
            val a = prune(actual)
            if (a is TRec && a.def !== e.def && a.def.isA(e.def)) {
                val up = upcast(a, e.def)
                if (up.args.indices.all { unify(up.args[it], e.args[it]) }) return
                err(n, "${what.ifEmpty { "値" }}: 型が合いません（期待: ${showTy(e)}、${a.def.name} の親: ${showTy(up)}）")
            }
        }
        if (e is TJava) {
            if (recView(actual)?.def?.javaSupers()?.any { e.clazz.isAssignableFrom(it) } == true) return
            val a = classOfStatic(actual)
            // プリミティブとその箱（float と Float など）は同じものとして扱う
            if (a != null && e.clazz.boxed().isAssignableFrom(a.boxed())) return
            if (conv == Conv.JAVA && a != null && JavaFunctions.accepts(e.clazz, a)) return // 関数 → Runnable など
        }
        val saved = anyInline
        anyInline = true
        try { mustFit(actual, expected, n, what) } finally { anyInline = saved }
    }

    /** 型 w の inline の約束を、型 a の値が守るか */
    private fun keepsInline(a0: Ty, w0: Ty): Boolean {
        val a = prune(a0)
        val w = prune(w0) as? TFun ?: return true
        return when (a) {
            is TFun -> (a.inline || !w.inline) && keepsInline(w.p, a.p) && keepsInline(a.r, w.r)
            TBroken -> true
            is TDyn -> !w.inline && keepsInline(a, w.r) // 約束があるか分からない
            else -> true
        }
    }

    // ---------- 単一化 ----------

    /** inline の印の違いは、mustAssign が向きも見て調べ終えている */
    private var anyInline = false

    fun unify(a: Ty, b: Ty): Boolean {
        val x = prune(a)
        val y = prune(b)
        if (x === y) return true
        // Dyn と合わせた型の中の未定の部分は Dyn にする（Dyn の Seq を map すると、要素は Dyn）
        if (x is TDyn) { dynify(y); return true }
        if (y is TDyn) { dynify(x); return true }
        if (x is TMeta) { if (occurs(x, y)) return false; x.ref = y; return true }
        if (y is TMeta) { if (occurs(y, x)) return false; y.ref = x; return true }
        return when {
            x is TCon && y is TCon -> x.name == y.name && x.args.size == y.args.size &&
                x.args.indices.all { unify(x.args[it], y.args[it]) }
            x is TFun && y is TFun -> (x.inline == y.inline || anyInline) && unify(x.p, y.p) && unify(x.r, y.r)
            x is TRec && y is TRec -> x.def === y.def && x.args.indices.all { unify(x.args[it], y.args[it]) }
            x is TParam && y is TParam -> x.id == y.id
            x is TJava && y is TJava -> x.clazz.isAssignableFrom(y.clazz) || y.clazz.isAssignableFrom(x.clazz)
            x is TNs && y is TNs -> x.ns === y.ns
            x is TTrait && y is TTrait -> x.def === y.def && x.args.indices.all { unify(x.args[it], y.args[it]) }
            x is TEnum && y is TEnum -> x.def === y.def && x.args.indices.all { unify(x.args[it], y.args[it]) }
            else -> false
        }
    }

    private fun dynify(t: Ty) {
        when (val x = prune(t)) {
            is TMeta -> x.ref = TDyn
            is TCon -> x.args.forEach { dynify(it) }
            is TFun -> { dynify(x.p); dynify(x.r) }
            is TRec -> x.args.forEach { dynify(it) }
            is TEnum -> x.args.forEach { dynify(it) }
            is TTrait -> x.args.forEach { dynify(it) }
            else -> {}
        }
    }

    private fun occurs(m: TMeta, t: Ty): Boolean = when (val x = prune(t)) {
        m -> true
        is TCon -> x.args.any { occurs(m, it) }
        is TFun -> occurs(m, x.p) || occurs(m, x.r)
        is TRec -> x.args.any { occurs(m, it) }
        is TEnum -> x.args.any { occurs(m, it) }
        is TTrait -> x.args.any { occurs(m, it) }
        else -> false
    }

    private fun instantiate(s: Scheme): Ty {
        if (s.params.isEmpty()) return s.ty
        val map = s.params.associateWith { fresh() as Ty }
        return subst(s.ty, map)
    }

    private fun subst(t: Ty, map: Map<TParam, Ty>): Ty = when (val x = prune(t)) {
        is TParam -> map[x] ?: x
        is TCon -> if (x.args.isEmpty()) x else TCon(x.name, x.args.map { subst(it, map) })
        is TFun -> TFun(subst(x.p, map), subst(x.r, map), x.inline)
        is TRec -> if (x.args.isEmpty()) x else TRec(x.def, x.args.map { subst(it, map) })
        is TEnum -> if (x.args.isEmpty()) x else TEnum(x.def, x.args.map { subst(it, map) })
        is TTrait -> if (x.args.isEmpty()) x else TTrait(x.def, x.args.map { subst(it, map) }, x.isSelf)
        else -> x
    }

    /** s の型。型引数 ps は args に、残りの型引数は新しい未定の型にする */
    private fun open(s: Scheme, ps: List<TParam>, args: List<Ty>): Ty {
        val map = ps.zip(args).toMap()
        return subst(s.ty, map + s.params.filter { it !in map }.associateWith { fresh() as Ty })
    }

    /** レコード r を、実装した trait t として見た型（型引数は、レコードの型引数を r のものに置き換える）*/
    private fun traitView(r0: TRec, t: TTraitDef): TTrait {
        val r = r0.def.ancestors().firstOrNull { t in it.traits }?.let { upcast(r0, it) } ?: r0
        val map = r.def.params.zip(r.args).toMap()
        return TTrait(t, (r.def.traitArgs[t] ?: t.params.map { TDyn }).map { subst(it, map) })
    }

    /** r を、親（か自分）の型 d として見た型 */
    private fun upcast(r: TRec, d: TRecordDef): TRec {
        var cur = r
        while (cur.def !== d) {
            val map = cur.def.params.zip(cur.args).toMap()
            cur = TRec(cur.def.parent!!, cur.def.parentArgs.map { subst(it, map) })
        }
        return cur
    }

    /** 型引数を持つレコード型の、フィールドの型（型引数を args で置き換える） */
    private fun fieldTy(r: TRec, i: Int): Ty = subst(r.def.fields[i].second, r.def.params.zip(r.args).toMap())

    /** レコード型に新しい未定の型引数を与える */
    private fun freshRec(d: TRecordDef): TRec = TRec(d, d.params.map { fresh() })

    private fun fn(vararg ts: Ty): Ty = ts.dropLast(1).foldRight(ts.last()) { p, acc -> TFun(p, acc) }

    // ---------- 組み込みの型 ----------

    private fun gen(vararg names: String, body: (List<TParam>) -> Ty): Scheme {
        val ps = names.map { param(it) }
        return Scheme(ps, body(ps))
    }

    private fun builtinScheme(name: String): Scheme = when (name) {
        "unit" -> Scheme(emptyList(), UNIT)
        "out" -> gen("T") { fn(it[0], TDyn) }          // out 自身を返す（"a" ~ out ~ out）
        "outln" -> gen("T") { fn(it[0], UNIT) }
        "loop" -> Scheme(emptyList(), fn(fn(UNIT, TDyn), UNIT))
        "is" -> gen("T") { (t) -> fn(t, TDyn, BOOL) }
        "and", "or" -> Scheme(emptyList(), fn(TDyn, TDyn, BOOL))
        "str" -> gen("T") { (t) -> fn(t, STRING) }
        "in" -> Scheme(emptyList(), fn(TDyn, STRING))
        "seq" -> Scheme(emptyList(), seq(TDyn)) // (1, "a") ~ seq のように、型の違う値も並べられる
        "collect" -> Scheme(emptyList(), fn(TDyn, seq(TDyn)))
        "toInt", "round" -> Scheme(emptyList(), fn(TDyn, INT))
        "toLong" -> Scheme(emptyList(), fn(TDyn, LONG))
        "toFloat" -> Scheme(emptyList(), fn(TDyn, FLOAT))
        "toDouble" -> Scheme(emptyList(), fn(TDyn, DOUBLE))
        "toShort" -> Scheme(emptyList(), fn(TDyn, SHORT))
        "toByte" -> Scheme(emptyList(), fn(TDyn, BYTE))
        "toChar" -> Scheme(emptyList(), fn(TDyn, CHAR))
        "irange" -> Scheme(emptyList(), fn(INT, INT, TJava(IntProgression::class.java)))
        "produce" -> Scheme(emptyList(), fn(fn(INT, TDyn), seq(TDyn)))
        "produceWithSize" -> gen("T") { (t) -> fn(fn(INT, t), INT, seq(t)) }
        "mean" -> Scheme(emptyList(), fn(TDyn, DOUBLE))
        "try" -> gen("T") { (t) -> fn(fn(UNIT, t), TDyn) }
        "panic" -> gen("T") { (t) -> fn(TDyn, t) }
        "randInt" -> Scheme(emptyList(), fn(TDyn, INT))
        "randDouble" -> Scheme(emptyList(), fn(TDyn, DOUBLE))
        "split" -> Scheme(emptyList(), fn(STRING, STRING, seq(STRING)))
        "size" -> Scheme(emptyList(), fn(TDyn, INT))
        "take", "takeLast", "drop", "dropLast" -> gen("T") { (t) -> fn(INT, seq(t), seq(t)) }
        "append" -> gen("T") { (t) -> fn(t, seq(t), seq(t)) }
        "indexOf" -> gen("T") { (t) -> fn(t, seq(t), INT) }
        else -> Scheme(emptyList(), TDyn) // get、dict、map、for など（for / map / filter は inferCall で扱う）
    }

    /** ランタイムの名前のうち型（Dict など）を、型の値にする */
    private fun runtimeType(name: String): Ty? {
        val v = rt?.rootScope?.findLocal(name)?.getValue() ?: return null
        return when (v) {
            is SeqTrait -> TTypeValue(TypeEntity.Builtin("Seq"))
            is CakeTypeObject -> TDyn
            is JavaSimpleType -> TTypeValue(TypeEntity.Java(v.clazz, null))
            is WrapperTypeObject -> TTypeValue(TypeEntity.Java(v.clazz, v.paramTypes.map { javaTy(it.clazz) })) // Builder
            else -> null
        }
    }

    /** 実行時に、その型の namespace（prelude の namespace String { … } など）に name があるか */
    /** 型 t の値に $name が使えるか。分からなければ null */
    private fun staticHasMember(t0: Ty, name: String): Boolean? = when (val t = prune(t0)) {
        is TRec -> if (t.def.fields.any { it.first == name } || t.def.findMember(name) != null || javaReceiverClass(t, name) != null || (isSeqRec(t) && seqHas(name))) true else null
        is TTrait -> if (name in t.def.ns.members) true else null
        is TEnum -> if (t.def.base?.findMember(name) != null) true else null
        is TCon, is TJava -> if (nsOfInstance(t)?.members?.containsKey(name) == true || runtimeNsHas(t, name) ||
            javaReceiverClass(t, name)?.methods?.any { it.name == name } == true) true else null
        is TFun -> null
        else -> null
    }

    /** namespace Seq に name があるか */
    private fun seqHas(name: String): Boolean = builtinNs["Seq"]?.members?.containsKey(name) == true || runtimeNsHas(seq(TDyn), name)

    private fun runtimeNsHas(t: Ty, name: String): Boolean {
        val r = rt ?: return false
        val owner: Any = when (val x = prune(t)) {
            is TCon -> if (x.name == "Seq") CakeSeq.Type else BUILTIN_CLASS[x.name] ?: return false
            is TJava -> if (isSeqLike(x.clazz)) CakeSeq.Type else x.clazz
            else -> return false
        }
        return try {
            when (owner) {
                is Class<*> -> r.classNamespace(owner).find(r, name) != null
                is CakeType -> owner.namespace(r).find(r, name) != null
                else -> false
            }
        } catch (_: Exception) {
            true // 分からなければ実行時に任せる
        }
    }

    /** for / map などの要素の型 */
    private fun elemOf(t: Ty): Ty = when (val x = prune(t)) {
        is TCon -> if (x.name == "Seq") x.args[0] else TDyn
        is TJava -> when {
            IntProgression::class.java.isAssignableFrom(x.clazz) -> INT
            x.clazz.isArray -> javaTy(x.clazz.componentType)
            else -> TDyn
        }
        else -> TDyn
    }

    /** a と b の両方になりうる値の型。合わなければ Dyn（if の両方の枝、? の両辺）*/
    private fun join(a: Ty, b: Ty): Ty {
        // 同じ enum のバリアントどうしは、その enum
        val ea = enumView(a)
        val eb = enumView(b)
        if (ea != null && eb != null && ea.def === eb.def && (prune(a) !is TRec || prune(b) !is TRec || (prune(a) as TRec).def !== (prune(b) as TRec).def)) {
            return if (ea.args.indices.all { unify(ea.args[it], eb.args[it]) }) ea else TDyn
        }
        // 継承したレコードどうしは、いちばん近い共通の親
        val ra = prune(a) as? TRec
        val rb = prune(b) as? TRec
        if (ra != null && rb != null && ra.def !== rb.def) ra.def.ancestors().firstOrNull { rb.def.isA(it) }?.let { d ->
            val ua = upcast(ra, d)
            return if (unify(ua, upcast(rb, d))) ua else TDyn
        }
        return if (unify(a, b)) a else TDyn
    }

    /** enum かそのバリアントの型なら、enum の型として見たもの */
    private fun enumView(t: Ty): TEnum? = when (val x = prune(t)) {
        is TEnum -> x
        is TRec -> x.def.enumOf?.let { TEnum(it, x.args) }
        else -> null
    }

    // ---------- 型式 ----------

    fun resolveType(te: TypeExpr, env: TEnv): Ty = when (te) {
        is TypeExpr.Fn -> TFun(resolveType(te.param, env), resolveType(te.result, env), te.inline).also {
            if (te.inline) prune(it.p).let { p -> if (p !is TFun && p !is TDyn && p !is TParam) errAt(te.pos, "inline は、関数を受け取る引数にだけ付けられます（実際: ${showTy(p)}）") }
        }
        is TypeExpr.JClass -> javaTy(loadClass(te.className, te.pos))
        is TypeExpr.Name -> resolveNamed(te, env)
    }

    private fun resolveNamed(te: TypeExpr.Name, env: TEnv): Ty {
        if (te.isParam) {
            return env.typeParams[te.path[0]]
                ?: errAt(te.pos, "型引数 ${te.path[0]}! が宣言されていません（let の @ の後の型か、enum や trait の名前の後の <${te.path[0]}!> に書きます）")
        }
        val b = env.find(te.path[0]) ?: errAt(te.pos, "型が見つかりません: ${te.path[0]}")
        var t = prune(instantiate(b.scheme))
        for (seg in te.path.drop(1)) {
            if (t is TBroken) break
            val ns = nsOfValue(t) ?: errAt(te.pos, "${showTy(t)} に $seg はありません")
            val m = ns.members[seg] ?: ((t as? TTypeValue)?.of as? TypeEntity.Enum)?.def?.member(seg) ?: errAt(te.pos, "${ns.name} に $seg はありません")
            t = prune(instantiate(m.scheme))
        }
        if (t is TBroken) return broken()
        val tv = t as? TTypeValue ?: errAt(te.pos, "型ではありません: $te")
        val args = te.args.map { resolveType(it, env) }
        return when (val e = tv.of) {
            is TypeEntity.Builtin -> when (e.name) {
                "Seq" -> when (args.size) {
                    0 -> seq(TDyn)
                    1 -> seq(args[0])
                    else -> errAt(te.pos, "Seq の型引数は1つです")
                }
                "Dyn" -> TDyn
                "Type" -> TCon("Type", listOf(args.singleOrNull() ?: if (args.isEmpty()) TDyn else errAt(te.pos, "Type の型引数は1つです")))
                "Function" -> TFun(TDyn, TDyn)
                else -> {
                    if (args.isNotEmpty()) errAt(te.pos, "${e.name} に型引数は付けられません")
                    TCon(e.name)
                }
            }
            is TypeEntity.Trait -> {
                val d = e.def
                when {
                    args.isEmpty() -> entityTy(e) // 型引数を省略すると Dyn（Self なら、その trait の型引数）
                    d.params.isEmpty() -> errAt(te.pos, "${d.name} に型引数は付けられません")
                    args.size == d.params.size -> TTrait(d, args)
                    else -> errAt(te.pos, "${d.name} の型引数は ${d.params.size} 個です")
                }
            }
            is TypeEntity.Enum -> {
                val d = e.def
                when {
                    args.isEmpty() -> entityTy(e)
                    args.size == d.params.size -> TEnum(d, args)
                    else -> errAt(te.pos, "${d.name} の型引数は ${d.params.size} 個です")
                }
            }
            is TypeEntity.Record -> {
                val d = e.def
                when {
                    args.size == d.params.size -> TRec(d, args)
                    args.isEmpty() -> entityTy(e) // 型引数を省略すると Dyn
                    else -> errAt(te.pos, "${d.name} の型引数は ${d.params.size} 個です")
                }
            }
            is TypeEntity.Java -> javaTy(e.clazz)
        }
    }

    private fun entityTy(e: TypeEntity): Ty = when (e) {
        is TypeEntity.Builtin -> when (e.name) {
            "Seq" -> seq(TDyn)
            "Dyn" -> TDyn
            "Type" -> TCon("Type", listOf(TDyn))
            "Function" -> TFun(TDyn, TDyn)
            else -> TCon(e.name)
        }
        is TypeEntity.Record -> TRec(e.def, e.selfArgs ?: e.def.params.map { TDyn })
        is TypeEntity.Java -> javaTy(e.clazz)
        is TypeEntity.Trait -> TTrait(e.def, e.selfArgs ?: e.def.params.map { TDyn }, isSelf = e.selfArgs != null)
        is TypeEntity.Enum -> TEnum(e.def, e.selfArgs ?: e.def.params.map { TDyn })
    }

    /** 型として使われたノード（<...> の中など）を型にする */
    private fun typeFromNode(n: INode, env: TEnv): Ty {
        if (n is NodeTypeExpr) return resolveType(n.type, env)
        val t = prune(infer(n, env))
        if (t is TBroken) return t
        return (t as? TTypeValue)?.let { entityTy(it.of) } ?: err(n, "型ではありません: ${showTy(t)}")
    }

    private fun loadClass(name: String, pos: SourcePos?): Class<*> = try {
        Class.forName(name, false, CakeRuntime::class.java.classLoader)
    } catch (e: ClassNotFoundException) {
        errAt(pos, "クラスが見つかりません: $name")
    }

    // ---------- namespace ----------

    private fun nsOfValue(t: Ty): NsInfo? = when (val x = prune(t)) {
        is TNs -> x.ns
        is TTypeValue -> when (val e = x.of) {
            is TypeEntity.Record -> e.def.ns
            is TypeEntity.Trait -> e.def.ns
            is TypeEntity.Enum -> e.def.ns
            is TypeEntity.Builtin -> builtinNs.getOrPut(e.name) { NsInfo(e.name) }
            is TypeEntity.Java -> javaNs.getOrPut(e.clazz) { NsInfo(e.clazz.simpleName) }
        }
        else -> null
    }

    /** 値の型から、$ で引く namespace */
    private fun nsOfInstance(t: Ty): NsInfo? = when (val x = prune(t)) {
        is TRec -> x.def.ns
        is TTrait -> x.def.ns
        is TCon -> builtinNs[x.name]
        is TJava -> if (isSeqLike(x.clazz)) builtinNs["Seq"] else javaNs[x.clazz]
        else -> null
    }

    // ---------- ブロック ----------

    private val weak = CakeRuntime.WEAK_NAMES.toMutableSet()

    /** 型注釈つきの let / var は、そのブロックの中で先に宣言しておく（再帰と相互再帰のため） */
    private fun hoist(children: List<INode>, env: TEnv): MutableList<NodeVarDecl> {
        val waiting = ArrayList<NodeVarDecl>()
        for (c in children) {
            // Result と try は、同じ名前を自分で宣言してもよい
            if (env === root && c is NodeVarDecl && c.name in CakeRuntime.WEAK_NAMES && weak.remove(c.name)) env.vars.remove(c.name)
            if (c is NodeVarDecl && c.typeArgs.isNotEmpty()) {
                val prev = env.vars[c.name]
                if (prev != null && !prev.overload) continue // エラーは宣言のところで
                val key = probe { c.typeArgs.map { typeFromNode(it, env) } } ?: continue
                val b = prev ?: Binding(Scheme(emptyList(), TDyn), false, overload = true).also { env.vars[c.name] = it }
                b.cands += OverloadCand(c, key, c.typeAnn?.let { probe { declScheme(c, env) } })
                continue
            }
            if (c is NodeVarDecl && c.typeAnn == null && c.typeArgs.isEmpty() && !env.vars.containsKey(c.name)) {
                if (env === top && c.name in redeclared && !hasFunction(c.init)) continue // let x: x + 1 の右の x は、前の入力の x
                // 型注釈のない let: 宣言より前（関数の本体からの再帰など）の参照は Dyn
                env.vars[c.name] = Binding(Scheme(emptyList(), TDyn), c.mutable, selfChainOfInit(c.init), c, forward = true)
                continue
            }
            if (c !is NodeVarDecl || c.typeAnn == null) continue
            if (env.vars.containsKey(c.name)) { soft { err(c, "${c.name} は既に宣言されています") }; continue }
            val s = probe { declScheme(c, env) } ?: run {
                // 型注釈に、このブロックで後から定義する型（レコードや trait）が出てくる: その型が決まるまでは Dyn にしておく
                env.vars[c.name] = Binding(Scheme(emptyList(), TDyn), c.mutable, selfChainOfInit(c.init), c, forward = true)
                waiting += c
                null
            } ?: continue
            hoisted[c] = s
            env.vars[c.name] = Binding(s, c.mutable, selfChainOfInit(c.init), c)
        }
        return waiting
    }

    /** hoist で型の決まらなかった宣言のうち、文 done を検査して型がそろったものを、注釈の型にする */
    private fun settle(waiting: MutableList<NodeVarDecl>, done: INode, env: TEnv) {
        waiting.removeAll { c ->
            if (c === done || env.vars[c.name]?.let { it.forward && it.decl === c } != true) return@removeAll true
            val s = probe { declScheme(c, env) } ?: return@removeAll false
            hoisted[c] = s
            env.vars[c.name] = Binding(s, c.mutable, selfChainOfInit(c.init), c)
            true
        }
    }

    private fun declScheme(c: NodeVarDecl, env: TEnv): Scheme {
        // @Add<Int, T!> の T は、型の本体の T
        val owned = if (c.operator == null) emptyList() else currentSelf?.params.orEmpty().toList()
        // 関数でない値の型（var d@Dict<K!, Int> など）の K! は、囲んでいる関数に K! があればそれを指す
        val outer = if (c.typeAnn is TypeExpr.Fn) env.ownerParams else env.ownerParams + env.typeParams.keys
        val ps = c.typeParams.filter { p -> p !in outer && owned.none { it.name == p } }.map { param(it) }
        val envT = TEnv(env, typeParams = env.typeParams + (owned + ps).associateBy { it.name })
        // 型の本体のメンバー: 本体の中からも、違う型引数の値に対して使えるように、型の型引数についても一般化しておく
        val self = currentSelf?.takeIf { c.operator == null && env.vars === it.ns.members }?.params.orEmpty()
        return Scheme(self + ps, resolveType(c.typeAnn!!, envT))
    }

    private fun selfChainOfInit(init: INode) = if (init is NodeFunction) CakeLinker.selfChainOf(init) else 0

    fun checkBlock(children: List<INode>, env: TEnv): Ty {
        val waiting = hoist(children, env)
        var t: Ty = UNIT
        for (c in children) {
            t = infer(c, env)
            settle(waiting, c, env)
            drainBodies()
        }
        return t
    }

    /** 関数本体: 最後の文の値を ret に合わせる */
    private fun checkBody(block: NodeBlock, env: TEnv, ret: Ty) {
        val cs = block.children
        if (cs.isEmpty()) { expect(UNIT, ret, block, "関数の値"); return }
        val waiting = hoist(cs, env)
        for (i in 0 until cs.size - 1) {
            infer(cs[i], env)
            settle(waiting, cs[i], env)
            drainBodies()
        }
        val last = cs.last()
        results[last] = ret
        if (last is NodeFunction) checkFn(last, ret, env)
        else {
            val t = infer(last, env)
            // Unit を返す関数が else のない if で終わるとき: if は文で、その値は使わない
            if (!(isCon(ret, "Unit") && last is NodeCall && isIfWithoutElse(last, env))) assign(t, ret, last, "関数の値")
        }
        drainBodies()
    }

    private fun drainBodies() {
        while (pendingBodies.isNotEmpty()) {
            val (def, body, outer) = pendingBodies.removeAt(0)
            // 本体の T! と Self は、この型の型引数を指す
            val env = TEnv(outer, typeParams = outer.typeParams + def.params.associateBy { it.name }, ownerParams = def.params.map { it.name }.toSet())
            val prev = currentSelf
            currentSelf = def
            try {
                if (def.incomplete && !def.inherits) def.ns.members["Super"] = brokenBinding()
                if (!soft { prepareInherit(def, body, env) }) def.incomplete = true
                body?.let { announceTraits(def, it, env) }
                body?.let { checkNsBody(def.ns, it, env, TTypeValue(TypeEntity.Record(def, def.params))) }
            } finally { currentSelf = prev }
            checkFieldTraits(def)
            warnNoHash(def)
            generalize(def.ns, def.params)
            def.parent?.takeIf { it.baseOf != null }?.let { checkVariant(def, it) }
        }
    }

    /** enum のバリアントが、値のない let をすべて実装しているか */
    private fun checkVariant(def: TRecordDef, base: TRecordDef) {
        fun byField(m: String) = def.fieldImpls.any { it.second == m }
        for ((f, _) in def.fields) if (base.findMember(f) != null && !(f in base.abstracts && byField(f)))
            soft { err(def.node, "フィールド $f は、${base.name} のメンバーと名前が重複しています") }
        if (!def.unsure()) for (a in base.abstracts) if (a !in def.ns.members && !byField(a)) soft { err(def.node, "${def.name}: ${base.name} の $a が実装されていません") }
    }

    /** Eq を実装しているのに、Hash がない（インタプリタは NodeInheritCheck）*/
    private fun warnNoHash(def: TRecordDef) {
        fun TRecordDef.has(trait: String) = traits.any { it.name == trait && it.node?.operators == true }
        if (def.has("Eq") && def.ancestors().none { it.has("Hash") }) rt?.warn(Operators.NO_HASH, (def.node?.body as? NodeBlock)?.eqBlock()?.pos ?: def.node?.pos)
    }

    private fun checkNsBody(ns: NsInfo, body: INode, env: TEnv, self: Ty?, instance: Ty? = null) {
        val nsEnv = TEnv(env, vars = ns.members, prefix = ns.name + ".")
        if (self != null) ns.members.putIfAbsent("Self", Binding(Scheme(emptyList(), self), false))
        val prev = bodySelf
        bodySelf = instance ?: (self as? TTypeValue)?.let { entityTy(it.of) }
        try {
            if (body is NodeBlock) checkBlock(body.children, nsEnv) else infer(body, nsEnv)
        } finally { bodySelf = prev }
    }

    private fun declare(env: TEnv, name: String, b: Binding, n: INode) {
        if (env.vars.containsKey(name)) err(n, "$name は既に宣言されています")
        env.vars[name] = b
    }

    // ---------- 関数 ----------

    /** 期待する型に合わせて関数リテラルを検査する */
    fun checkFn(f: NodeFunction, expected: Ty, env: TEnv): Ty {
        if (prune(expected) !is TTrait) boxInner(expected)?.let { return checkFn(f, it, env) } // (Int -> Int)? の場所
        when (val e = prune(expected)) {
            is TFun -> {
                val ann = f.paramType?.let { paramTy(it, env) }
                val p = if (ann != null) {
                    assign(e.p, ann, f, "引数 ${f.paramName}")
                    ann
                } else {
                    val p0 = prune(e.p)
                    if (p0 is TMeta && (f.paramName != null || f.isDestructuring)) p0.ref = TDyn // 型注釈のない引数は Dyn
                    prune(p0)
                }
                val bodyEnv = TEnv(env, fn = if (f.paramName != null || f.isDestructuring) FnCtx(e.r) else env.fn)
                bindParam(f, p, bodyEnv)
                if (isResult(e.r)) guarded += f
                inFunction(f, env) { checkBody(f.block, bodyEnv, e.r) }
                if (f.paramName == null) prune(p).let { if (it is TMeta) it.ref = UNIT }
                if (e.inline) f.inline = true
                if (f.inline) inlineParam(f, p)
                return TFun(p, e.r, f.inline).also { nodeTypes[f] = it }
            }
            is TDyn -> return checkFn(f, TFun(TDyn, TDyn), env)
            is TMeta -> {
                val t = inferFn(f, env)
                expect(t, e, f)
                return t
            }
            else -> err(f, "ここには関数を置けません（期待: ${showTy(e)}）" +
                if (e is TJava && JavaFunctions.method(e.clazz) != null) "。{ … } ~ ${e.clazz.simpleName} と書けば、その型の値になります" else "")
        }
    }

    private fun inlineParam(f: NodeFunction, p: Ty) {
        val t = prune(p)
        if (t !is TFun && t !is TDyn && t !is TParam && t !is TMeta) soft { err(f, "inline は、関数を受け取る引数にだけ付けられます（${f.paramName} の型: ${showTy(t)}）") }
    }

    /** 引数の型注釈。間違っていれば知らせて、本体の検査は続ける */
    private fun paramTy(te: TypeExpr, env: TEnv): Ty {
        var t: Ty = TBroken
        soft { t = resolveType(te, env) }
        return t
    }

    /** 引数を本体の環境に置く。{ (a, b) | … } の分割代入の名前は Dyn */
    private fun bindParam(f: NodeFunction, p: Ty, bodyEnv: TEnv) {
        val d = f.param as? CakeArgument.Destructuring
        if (d != null) {
            for (nm in d.names) {
                val x = nm.removePrefix("_")
                if (x.isNotEmpty()) bodyEnv.vars[x] = Binding(Scheme(emptyList(), TDyn), false)
            }
        } else {
            bodyEnv.vars[f.paramName ?: "it"] = Binding(Scheme(emptyList(), if (guessing) guess(f, p) else p), false)
        }
        paramTypes[f] = p
    }

    /** 文脈のない関数リテラル */
    private fun inferFn(f: NodeFunction, env: TEnv): Ty {
        val p: Ty = when {
            f.paramType != null -> paramTy(f.paramType!!, env)
            f.paramName == null && !f.isDestructuring -> fresh() // 暗黙の it: 本体の使い方で決まらなければ Unit
            else -> TDyn // 型注釈のない引数は Dyn
        }
        val ret = fresh()
        val bodyEnv = TEnv(env, fn = if (f.paramName != null || f.isDestructuring) FnCtx(ret) else env.fn)
        bindParam(f, p, bodyEnv)
        inFunction(f, env) { checkBody(f.block, bodyEnv, ret) }
        prune(p).let { if (it is TMeta) it.ref = UNIT }
        if (f.inline) inlineParam(f, p)
        return TFun(p, ret, f.inline)
    }

    /** 関数リテラルなら期待する型で、それ以外は推論して合わせる（代入の規則） */
    private fun checkAssign(n: INode, expected: Ty, env: TEnv, what: String, conv: Conv = Conv.NONE) {
        if (n is NodeFunction) checkFn(n, expected, env)
        else if (n is NodeMatch) checkMatchFn(n, expected, env)
        else assign(infer(n, env), expected, n, what, conv)
    }

    // ---------- 呼び出し ----------

    /** (target, [引数…]) に平らにする。f(a)(b) の入れ子は f, [a, b] になる */
    private fun spine(n: NodeCall): Pair<INode, List<INode>> {
        val groups = ArrayList<List<INode>>()
        var cur: INode = n
        while (cur is NodeCall) {
            groups.add(cur.args)
            cur = cur.target
        }
        return cur to groups.asReversed().flatten()
    }

    private fun asFun(t: Ty, n: INode): Pair<Ty, Ty> = when (val x = prune(t)) {
        is TFun -> x.p to x.r
        is TDyn -> x to x
        is TMeta -> {
            val p = fresh()
            val r = fresh()
            x.ref = TFun(p, r)
            p to r
        }
        is TRec if isSeqRec(x) -> TDyn to seq(TDyn) // 末尾に足す
        is TCon -> if (x.name == "Seq") x.args[0] to x else notFun(x, n)
        is TTypeValue -> ctorType(x.of)?.let { asFun(it, n) } ?: TBroken.let { b -> soft { err(n, "${showTy(x)} は呼び出せません") }; b to b }
        else -> notFun(x, n)
    }

    /** 関数でないものを呼び出した。引数の検査は続ける */
    private fun notFun(x: Ty, n: INode): Pair<Ty, Ty> {
        soft { err(n, "関数ではありません: ${showTy(x)}") }
        return TBroken to TBroken
    }

    private fun ctorType(e: TypeEntity): Ty? = when (e) {
        is TypeEntity.Record -> {
            val r = freshRec(e.def)
            if (e.def.ownCount == 0) fn(TDyn, r) // unit ~ T
            else fn(*((0 until e.def.ownCount).map { fieldTy(r, it) } + r).toTypedArray())
        }
        is TypeEntity.Java -> e.ctorParams?.let { ps ->
            val ty = javaTy(e.clazz).let { t -> if (e.clazz.constructors.any { sameParams(it, ps) && JavaArgs.throwing(it) }) result(t) else t }
            if (ps.isEmpty()) fn(TDyn, ty) else fn(*(ps + ty).toTypedArray())
        } ?: if (JavaConstructors.of(e.clazz).isEmpty()) null else fn(TDyn, TDyn) // <型> なし: 引数から選ぶ
        is TypeEntity.Builtin, is TypeEntity.Trait, is TypeEntity.Enum -> null
    }

    // ---------- オーバーロード ----------

    private object SeqKey
    private object FnArg

    /** 型の、実行時の型の比較に使う形（クラス、SeqKey、レコードの定義）。実行時の型が決まらなければ null */
    private fun keyOf(t: Ty): Any? = when (val x = prune(t)) {
        is TBroken -> null
        is TDyn -> Any::class.java // _
        is TCon -> when (x.name) {
            "Unit" -> Unit::class.java
            "Seq" -> SeqKey
            else -> BUILTIN_CLASS[x.name]
        }
        is TFun -> CakeFunction::class.java
        is TJava -> x.clazz.boxed()
        is TRec -> x.def
        else -> null
    }

    /** 引数の、実行時の型。静的に1つに決まらなければ null（関数は FnArg）*/
    private fun actualOf(t: Ty): Any? = when (val x = prune(t)) {
        is TDyn, is TMeta -> null
        is TFun -> FnArg
        is TJava -> if (Modifier.isFinal(x.clazz.modifiers)) x.clazz.boxed() else null // サブクラスかもしれない
        is TRec -> if (mayHaveSub(x.def)) null else x.def
        else -> keyOf(x)
    }

    private fun keyAssign(k: Any?, other: Any?): Boolean = when {
        k == Any::class.java -> true // _ は何でも受け取る
        k is Class<*> && other is Class<*> -> k.isAssignableFrom(other)
        k is Class<*> && other is TRecordDef -> other.javaSupers().any { k.isAssignableFrom(it) }
        k === SeqKey && other is TRecordDef -> other.ancestors().any { SeqTrait.isSeqRecord(it.node) }
        k is TRecordDef && other is TRecordDef -> other.isA(k)
        else -> k === other
    }

    /** op は、@Sub<R, V> の演算として調べるときの記号（引数は右辺だけ。n.target の左が左辺）*/
    private fun overloadCall(n: NodeCall, b: Binding, env: TEnv, op: String? = null): Ty {
        val member = n.target is NodeMember
        val name = if (member) (n.target as NodeMember).name else (n.target as NodeVar).name
        val argTys = n.args.map { if (it is NodeFunction) null else infer(it, env) }
        val actual = argTys.map { t -> if (t == null) FnArg else actualOf(t) }
        val keys = b.cands.map { c -> c.key.map(::keyOf) }
        val unknown = actual.any { it == null } || keys.any { k -> k.any { it == null } }
        val choice = if (unknown) OverloadChoice.Unknown else selectOverload<Any?, Any?>(
            keys, actual,
            eq = { k, a -> a !== FnArg && k == a },
            assign = { k, a ->
                when {
                    a === FnArg -> when {
                        k == Any::class.java || k == CakeFunction::class.java -> true
                        k === SeqKey || k is TRecordDef -> false
                        k is Class<*> && k.isInterface -> null // 実行時の関数のクラスによる
                        else -> false
                    }
                    else -> keyAssign(k, a)
                }
            },
            keyAssign = ::keyAssign,
        )
        val ty: Ty = when (choice) {
            is OverloadChoice.Chosen -> {
                val cand = b.cands[choice.index]
                if (!member) overloadCalls[n] = cand.decl
                cand.scheme?.let { instantiate(it) } ?: TDyn
            }
            OverloadChoice.None -> if (argTys.any { it != null && unsure(it) }) known()
                else if (op != null) err(n, "$op に使えない型です: ${showTy(((n.target as NodeMember).target as TypedNode).type)} と ${showTy(argTys[0]!!)}（右辺に使える型: ${b.cands.joinToString("、") { showTy(it.key[0]) }}）")
                else err(n, "$name に、引数の型（${argTys.joinToString { it?.let(::showTy) ?: "関数" }}）に合う候補がありません")
            is OverloadChoice.Conflict -> err(n, "$name: " + overloadConflict(
                argTys.joinToString { it?.let(::showTy) ?: "関数" }, choice.indices.map { i -> b.cands[i].key.joinToString { showTy(it) } }))
            OverloadChoice.Ambiguous, OverloadChoice.Unknown -> TDyn // 実行時に選ぶ（残りの引数を待って選ぶこともある）
        }
        callees[n] = ty
        if (!member) nodeTypes[n.target] = ty // N.f の値は、実行時に候補を選ぶ関数のまま
        return applyArgs(ty, n.args, env, n, argTys)
    }

    /**
     * namespace N のオーバーロードを N.f と書いて、引数 count 個で呼ぶときの候補。
     * 実行時は引数を1つずつ見て選ぶので、候補の引数の数がそろっていて、結果が必ず同じになるときだけ
     */
    private fun overloadedMember(t: INode, count: Int, env: TEnv): Binding? {
        if (t !is NodeMember || t.typeArgNodes != null) return null
        val ns = prune(inferTarget(t.target, env)) as? TNs ?: return null
        val b = ns.ns.members[t.name]?.takeIf { it.overload } ?: return null
        val sizes = b.cands.map { it.key.size }.distinct()
        return b.takeIf { sizes.size == 1 && count <= sizes[0] }
    }

    /** 関数の型 ft に引数を順に渡したときの型（引数の型を検査する）*/
    private fun applyArgs(ft0: Ty, args: List<INode>, env: TEnv, n: INode, known: List<Ty?>? = null): Ty {
        var ft = ft0
        val ps = ArrayList<Ty>()
        for (a in args) {
            val (p, r) = asFun(ft, n)
            ps += p
            ft = r
        }
        args.forEachIndexed { i, a ->
            if (a !is NodeFunction && a !is NodeMatch) assign(known?.getOrNull(i) ?: infer(a, env), ps[i], a, "${i + 1}番目の引数")
        }
        args.forEachIndexed { i, a -> if (a is NodeFunction) checkFn(a, ps[i], env) }
        args.forEachIndexed { i, a -> if (a is NodeMatch) checkMatchFn(a, ps[i], env) }
        return ft
    }

    /** 組み込みの name（ユーザーが同じ名前を宣言していない）か */
    private fun isBuiltin(target: INode, name: String, env: TEnv): Boolean =
        target is NodeVar && target.name == name && target.typeArgs == null && env.find(name) === root.vars[name] && root.vars[name]?.decl == null

    private fun isIfWithoutElse(n: NodeCall, env: TEnv): Boolean {
        val (target, args) = spine(n)
        return target is NodeVar && target.name == "if" && env.find("if") === ifBinding && args.size == 2
    }

    /** cond ~ if { A } の then の値の型（else がないので、cond が偽なら Maybe.Null） */
    private fun ifThen(n: NodeCall, env: TEnv): Ty? {
        val (target, args) = spine(n)
        if (target !is NodeVar || target.name != "if" || env.find("if") !== ifBinding || args.size != 2) return null
        if (args.any { it is NodeVar && it.isUnderscore() }) return null
        expect(infer(args[1], env), BOOL, args[1], "if の条件")
        val t = fresh()
        checkAssign(args[0], TFun(UNIT, t), narrowed(args[1], env), "if のブロック")
        noteInline(n, env, t)
        return t
    }

    // ---------- (v, T) ~ is での絞り込み ----------

    /** 条件 cond が true のときの環境: (v, T) ~ is で調べた変数（let か引数）を、型 T の値として使える。&& でつないでもよい */
    private fun narrowed(cond: INode, env: TEnv): TEnv {
        val found = LinkedHashMap<String, Binding>()
        fun visit(n: INode) {
            if (n is NodeLogic) { if (n.isAnd) { visit(n.left); visit(n.right) }; return }
            if (n !is NodeCall || n.args.size != 2 || !isBuiltin(n.target, "is", env)) return
            val v = n.args[0] as? NodeVar ?: return
            if (v.findRoot || v.typeArgs != null || v.isUnderscore()) return
            val b = found[v.name] ?: env.find(v.name) ?: return
            if (b.mutable || b.overload || b.forward || b.scheme.params.isNotEmpty()) return // var は、途中で変わりうる
            val tv = nodeTypes[n.args[1]]?.let { prune(it) }
            if (tv is TBroken) { found[v.name] = brokenBinding(); return }
            val e = (tv as? TTypeValue)?.of ?: return
            val t = narrowTo(b.scheme.ty, e) ?: return
            found[v.name] = Binding(Scheme(emptyList(), t), false, 0, b.decl)
        }
        visit(cond)
        return if (found.isEmpty()) env else TEnv(env, vars = found)
    }

    /**
     * 型 cur の値が e でもあると分かったときの型。cur としての使い方を失わないものだけを絞り込む
     * （Dyn は、そのままで何にでも使えるので変えない）
     */
    private fun narrowTo(cur: Ty, e: TypeEntity): Ty? {
        val c = prune(cur)
        /** r を親や trait として見たときの型引数を、分かっているもの（want）に合わせる。決まらない型引数は Dyn */
        fun fit(r: TRec, seen: List<Ty>, want: List<Ty>): Ty? {
            if (!seen.indices.all { unify(seen[it], want[it]) }) return null
            r.args.forEach { a -> prune(a).let { if (it is TMeta) it.ref = TDyn } }
            return r
        }
        return when (e) {
            is TypeEntity.Record -> {
                val d = e.def
                when {
                    d.baseOf != null -> null
                    c is TEnum -> if (d.enumOf === c.def) TRec(d, c.args) else null
                    c is TTrait -> if (!c.isSelf && d.ancestors().any { c.def in it.traits }) freshRec(d).let { fit(it, traitView(it, c.def).args, c.args) } else null
                    c is TRec -> if (d !== c.def && d.isA(c.def)) freshRec(d).let { fit(it, upcast(it, c.def).args, c.args) } else null
                    c is TJava -> if (d.javaSupers().any { c.clazz.isAssignableFrom(it) }) freshRec(d).let { fit(it, emptyList(), emptyList()) } else null
                    else -> null
                }
            }
            is TypeEntity.Enum -> {
                val t = TEnum(e.def, e.def.params.map { TDyn })
                if (c is TTrait && !c.isSelf && c.args.isEmpty() && recView(t)?.def?.traits?.contains(c.def) == true) t else null
            }
            is TypeEntity.Java -> if (c is TJava && c.clazz != e.clazz && c.clazz.isAssignableFrom(e.clazz)) javaTy(e.clazz) else null
            is TypeEntity.Builtin, is TypeEntity.Trait -> null
        }
    }

    /** l ? r: l が Maybe.Null なら r、Maybe.Value ならその中身 */
    private fun question(n: NodeQuestion, env: TEnv): Ty {
        val l = n.left
        val thenTy = (l as? NodeCall)?.let { ifThen(it, env) }
        if (thenTy != null) {
            nodeTypes[l] = TDyn
            return join(thenTy, infer(n.right, env))
        }
        val a = prune(infer(l, env))
        val b = infer(n.right, env)
        if (a is TDyn) { return TDyn }
        // Maybe: Value なら value（型は T）、Null なら右辺
        // Result: Value なら value、Error なら右辺。Box を実装した型: unwrap の値があればそれ、なければ右辺
        boxInner(a)?.let { v ->
            if (a !is TRec || builtinBox(a) == null) return join(v, b)
            return if (a.def.variantName == "Value") v else b
        }
        return join(a, b)
    }

    // ---------- その場で実行する引数（InlineCheck が使う）----------

    private val inlineArgs = IdentityHashMap<INode, InlineArgs>()
    /** オーバーロードの呼び出しで選んだ候補の型 */
    private val callees = IdentityHashMap<NodeCall, Ty>()

    /** 関数を、その場で実行する組み込みの関数: 最初の引数が、その関数。値は、必要な引数の数 */
    private val runsNow = mapOf("for" to 2, "repeat" to 2, "loop" to 1, "try" to 1, "produce" to 1, "produceWithSize" to 2)
    /** 遅延しない Seq の関数（map、filter などは、使うときに計算する）*/
    private val runsNowSeq = setOf("each", "count", "any", "all", "find", "fold", "reduce")

    /** 関数リテラル f の引数に inline が付いているか。{ x, y | … } なら 2 つ */
    private fun inlineFlags(f: INode?): List<Boolean>? {
        var cur = f as? NodeFunction ?: return null
        val out = arrayListOf(cur.inline)
        for (i in 1 until cur.arity) {
            cur = cur.block.children.singleOrNull() as? NodeFunction ?: break
            out += cur.inline
        }
        return out
    }

    /** すべての候補が印を付けている引数だけ */
    private fun common(fs: List<List<Boolean>?>): List<Boolean>? {
        if (fs.isEmpty() || fs.any { it == null }) return null
        return List(fs.maxOf { it!!.size }) { i -> fs.all { it!!.getOrElse(i) { false } } }
    }

    /** 呼び出し n（t はその値の型）の引数のうち、その場で実行する関数を受け取るものを記録する */
    private fun noteInline(n: NodeCall, env: TEnv, t: Ty?) {
        val (target, args) = spine(n)
        var partial = args.any { it is NodeVar && it.isUnderscore() } || t?.let { prune(it) } is TFun
        var flags: List<Boolean>? = null
        val unknown = nodeTypes[target]?.let { prune(it) } is TDyn
        if (target is NodeVar && target.name == "if" && target.typeArgs == null && env.find("if") === ifBinding) {
            flags = listOf(true, args.size == 3 || args.getOrNull(1) is NodeFunction)
            partial = partial || args.size == 1 || (args.size == 2 && args[1] is NodeFunction)
        }
        if (flags == null) runsNow.entries.firstOrNull { isBuiltin(target, it.key, env) }?.let { (_, k) ->
            flags = listOf(true)
            partial = partial || args.size < k
        }
        if (flags == null) seqCallback(target, args, env)?.let { (i, cb, _) ->
            flags = List(i + 1) { it == i && cb.name in runsNowSeq }
            partial = partial || args.size < i + (if (target is NodeDollar) 1 else 2)
        }
        if (flags == null && target is NodeDollar && target.name == "map" && target.target?.let { nodeTypes[it] }?.let { builtinBox(it) } != null) flags = listOf(true)
        if (flags == null) {
            var cur = n
            while (cur.target is NodeCall) cur = cur.target as NodeCall
            var ty = (callees[cur] ?: nodeTypes[target])?.let { prune(it) }
            if (ty is TFun) {
                val out = ArrayList<Boolean>()
                while (ty is TFun && out.size < args.size) { out += ty.inline; ty = prune(ty.r) }
                flags = out
            } else {
                // 型の決まっていない関数（自分自身の呼び出しや、標準の prelude.cake の関数）: 書いた印を見る
                val b = (target as? NodeVar)?.let { env.find(it.name) }
                flags = when {
                    target is NodeDollar -> dollarMembers[target]?.let { inlineFlags(it.decl.init) }
                    b == null -> null
                    b.overload -> common(b.cands.map { inlineFlags(it.decl.init) })
                    b.decl != null -> if (b.mutable) null else inlineFlags(b.decl.init)
                    b === root.vars[target.name] -> when (val v = rt?.rootScope?.findLocal(target.name)) {
                        null -> null
                        is org.crpth.cake.VariableOverloaded -> common(v.values.values.map { inlineFlags((it.value as? org.crpth.cake.func.CakeClosure)?.node) })
                        else -> inlineFlags((v.getValue() as? org.crpth.cake.func.CakeClosure)?.node)
                    }
                    else -> null
                }
                flags?.let { partial = partial || args.size < it.size }
            }
        }
        // f(a)(b) の入れ子は、内側の呼び出しにも分けて記録する
        var cur: INode = n
        var end = args.size
        while (cur is NodeCall) {
            val from = end - cur.args.size
            inlineArgs[cur] = InlineArgs((from until end).map { flags?.getOrElse(it) { false } == true }, if (cur === n) partial else true, unknown && flags == null)
            end = from
            cur = cur.target
        }
    }

    private fun inferCall(n: NodeCall, env: TEnv): Ty {
        superArgChecks[n]?.let { check -> check(n.args, env); return TDyn } // <- U[式, …]
        if ((n.target as? NodeDollar)?.viaSuper == true) superCall(n, n.target, env)?.let { return it }
        val (target, args) = spine(n)

        // v ~ match { … }: 値の型を先に決めてから枝を検査する
        if (n.target is NodeMatch && n.args.size == 1) {
            val m = n.target
            val s = infer(n.args[0], env)
            val r = matchType(m, s, env)
            nodeTypes[m] = TFun(s, r)
            return r
        }

        // r ~ [x: 1] / r ~ R[x: 1]: レコードのコピー
        if (n.target is NodeCopy && n.args.size == 1) {
            val s = infer(n.args[0], env)
            val t = copyType(n.target, s, env)
            nodeTypes[n.target] = TFun(s, t)
            return t
        }

        // n ~ repeat { i | … }
        if (args.size == 2 && isBuiltin(target, "repeat", env)) {
            expect(infer(args[1], env), INT, args[1], "repeat の回数")
            checkArity(args[0], 1, "repeat", n)
            checkAssign(args[0], TFun(INT, TDyn), env, "repeat のブロック")
            return UNIT
        }

        // Java のメソッド: 引数の数と型から選ぶ
        if ((target is NodeMember || target is NodeDollar) && args.none { it is NodeVar && it.isUnderscore() }) {
            val site = javaMember(target, env)
            if (site != null) {
                // (b) ~ ((a) ~ obj$m): 内側の呼び出しで選んだメソッドの結果に渡す
                if (n.target !== target) return applyArgs(infer(n.target, env), n.args, env, n)
                javaCallSite(n, target, site, env)?.let { return it }
            }
        }

        // { 式 } ~ try: 式の型が T なら Result<T>
        if (args.size == 1 && isBuiltin(target, "try", env)) {
            infer(target, env)
            val t = fresh()
            checkAssign(args[0], TFun(UNIT, t), env, "try のブロック")
            return if (isResult(t)) enumView(t)!! else result(enumView(t) ?: t) // もともと Result なら二重には包まない
        }

        // f ~ r$map（r は T? か Result<T>）
        if (n.args.size == 1 && n.target is NodeDollar && !n.target.viaSuper && n.target.name == "map" && n.target.target != null) {
            builtinBox(inferTarget(n.target.target, env))?.let { box ->
                nodeTypes[n.target] = TDyn
                val r = fresh()
                checkArity(n.args[0], 1, "map", n)
                checkAssign(n.args[0], TFun(box.args[0], r), env, "map の関数")
                return enumView(r)?.takeIf { it.def === box.def } ?: TEnum(box.def, listOf(enumView(r) ?: r))
            }
        }

        // オーバーロード: 引数の静的な型から候補を選ぶ
        if (target is NodeVar && target.typeArgs == null && env.find(target.name)?.overload == true &&
            args.none { it is NodeVar && it.isUnderscore() }) {
            // f の直接の呼び出し（a ~ f）の引数だけで選ぶ。b ~ (a ~ f) の b はその結果に渡す
            if (n.target !is NodeVar) return applyArgs(infer(n.target, env), n.args, env, n)
            return overloadCall(n, env.find(target.name)!!, env)
        }

        if (args.none { it is NodeVar && it.isUnderscore() }) {
            overloadedMember(n.target, n.args.size, env)?.let { infer(n.target, env); return overloadCall(n, it, env) }
        }

        // _ による部分適用と、オーバーロードされた関数: 値は Dyn
        if (args.any { it is NodeVar && it.isUnderscore() } ||
            (target is NodeVar && target.typeArgs == null && env.find(target.name)?.overload == true)) {
            if (!(target is NodeVar && target.typeArgs == null && env.find(target.name)?.overload == true)) infer(target, env)
            args.forEach { if (!(it is NodeVar && it.isUnderscore())) infer(it, env) }
            return TDyn
        }

        // cond ~ if { A }（A の型が T なら T?。偽なら Maybe.Null）  /  cond ~ if { A } { B }
        if (target is NodeVar && target.name == "if" && env.find("if") === ifBinding && args.size in 2..3) {
            val cond = args.last()
            expect(infer(cond, env), BOOL, cond, "if の条件")
            val yes = narrowed(cond, env)
            return if (args.size == 2) {
                val t = fresh()
                checkAssign(args[0], TFun(UNIT, t), yes, "if のブロック")
                enumView(t)?.takeIf { it.def === maybeDef } ?: maybe(t) // もともと Maybe なら二重には包まない
            } else {
                val t1 = fresh()
                val t2 = fresh()
                checkAssign(args[0], TFun(UNIT, t1), yes, "if のブロック")
                checkAssign(args[1], TFun(UNIT, t2), env, "else のブロック")
                join(t1, t2)
            }
        }

        // xs ~ for { x | … }、xs ~ map { … }、xs ~ filter { … }: 要素の型を引数の型にする
        if (args.size == 2 && (isBuiltin(target, "for", env) || isBuiltin(target, "map", env) || isBuiltin(target, "filter", env))) {
            val name = (target as NodeVar).name
            val coll = infer(args[1], env)
            val e = seqElem(coll) ?: elemOf(coll)
            val r = fresh()
            checkArity(args[0], 1, name, n)
            checkAssign(args[0], TFun(e, if (name == "map") r else TDyn), env, "$name のブロック")
            return when (name) {
                "for" -> UNIT
                "map" -> if (seqElem(coll) != null) seq(elemTy(r)) else TDyn
                else -> seqElem(coll)?.let { seq(it) } ?: TDyn
            }
        }

        seqBuiltin(target, args, env, n)?.let { return it }

        val calleeTy = prune(infer(target, env))
        // コンストラクタと Java のメソッドは、実行時に数を変換する
        val conv = when {
            javaRefs[target] != null || (calleeTy as? TTypeValue)?.of is TypeEntity.Java -> Conv.JAVA
            calleeTy is TTypeValue -> Conv.WIDEN
            else -> Conv.NONE
        }
        // <型> を書かない Java のコンストラクタ: 引数の数と型から選ぶ
        ((calleeTy as? TTypeValue)?.of as? TypeEntity.Java)?.takeIf { it.ctorParams == null }?.let { return constructorSite(n, target, it.clazz, env) }
        // xs$map { x | … } など、関数を受け取る Seq の関数
        seqCallback(target, args, env)?.let { (i, cb, elem) ->
            var result: Ty = TDyn
            args.forEachIndexed { j, a -> if (j == i) result = checkCallback(a, cb, elem, env, n) else infer(a, env) }
            return if (args.size == i + 1 && target is NodeDollar) callbackResult(cb.name, elem, result, nodeTypes[target.target!!]!!) else TDyn
        }
        var ft: Ty = calleeTy
        val ps = ArrayList<Ty>()
        val elems = HashSet<Int>() // Seq の要素になる引数
        for (a in args) {
            if (isCon(prune(ft), "Seq") || (target is NodeDollar && target in seqMembers)) elems += ps.size
            val (p, r) = asFun(ft, n)
            ps += p
            ft = r
        }
        // 関数リテラル以外を先に（型引数がここで決まる）
        args.forEachIndexed { i, a ->
            if (a !is NodeFunction) {
                val t = infer(a, env)
                if (i in elems) assignElem(t, ps[i], a, "${i + 1}番目の引数") else assign(t, ps[i], a, "${i + 1}番目の引数", conv)
            }
        }
        // 関数リテラルは、決まった型を文脈にして検査する
        args.forEachIndexed { i, a ->
            val to = (prune(ps[i]) as? TJava)?.clazz.takeIf { conv == Conv.JAVA }
            if (a is NodeFunction) { if (to == null || !checkSam(a, to, env)) checkFn(a, ps[i], env) }
        }

        // Java のメソッド・コンストラクタが静的に1つに決まるなら、記録して戻り値の型を使う
        javaRefs[target]?.let { ref ->
            val given = args.size + (if (ref.form == RefForm.BOUND) 1 else 0)
            if (given == ref.arity) {
                val ret = returnTy(ref.method)
                javaCalls[n] = when (ref.form) {
                    RefForm.STATIC -> JavaCall(ref.method, null, args, ret)
                    RefForm.RECEIVER_LAST -> JavaCall(ref.method, args.last(), args.dropLast(1), ret)
                    RefForm.BOUND -> JavaCall(ref.method, ref.receiver, args, ret)
                }
                return ret
            }
            if (given < ref.arity) {
                javaPartials[n] = JavaPartial(ref, args)
                return ft
            }
        }
        constructorCall(target, args, env)?.let { jc ->
            javaCalls[n] = jc
            return jc.resultType
        }
        return ft
    }

    // ---------- 演算子 ----------

    private fun arith(n: AbsNodeBinaryOp, env: TEnv, op: String): Ty {
        val a = prune(infer(n.left, env))
        val b = prune(infer(n.right, env))
        if (a is TDyn || b is TDyn) return TDyn
        if (op == "+") {
            if (isSeqRec(a)) operator(n, a, b, op)?.let { return it } // @Add も実装した型（Set など）
            if (isSeqRec(a) || isSeqRec(b)) return seq(TDyn)
            if (isCon(b, "Seq") && !isCon(a, "Seq")) { // 値 + Seq は先頭に追加
                assignElem(a, (b as TCon).args[0], n.left, "追加する値")
                return b
            }
            if (isCon(a, "Seq")) {
                if (isCon(b, "Seq")) assign(b, a, n.right, "連結する Seq") else assignElem(b, (a as TCon).args[0], n.right, "追記する値")
                return a
            }
            if (isCon(a, "String")) return STRING
            if (isCon(b, "String") && a !is TMeta) return STRING
        }
        if (isNum(a) && isNum(b)) return RANKED[maxOf(numRank(a)!!, numRank(b)!!)]
        if (op == "+" && ((isCon(a, "Char") && numRank(b) == 0) || (numRank(a) == 0 && isCon(b, "Char")))) return CHAR
        if (op == "-" && isCon(a, "Char") && isCon(b, "Char")) return INT
        if (op == "-" && isCon(a, "Char") && numRank(b) == 0) return CHAR
        operator(n, a, b, op)?.let { return it }
        if (isNumber(a) || isNumber(b)) return TDyn
        if (unsure(a) || unsure(b)) known()
        if (a is TMeta || b is TMeta) err(n, "$op の型が決まりません（${showTy(a)} と ${showTy(b)}）。型注釈を書いてください")
        err(n, "$op に使えない型です: ${showTy(a)} と ${showTy(b)}")
    }

    /** t が演算子の trait を実装していれば、実装した型として見たもの */
    private fun operatorView(t: Ty, trait: String): Ty? = recView(t)?.let { r ->
        r.def.ancestors().firstOrNull { d -> d.traits.any { it.name.substringAfterLast('.') == trait && it.node?.operators == true } }?.let { it.valueTy(upcast(r, it).args) }
    }

    /** 演算子の trait（@Add など）を実装したレコードの演算。規則は node/Operators.kt と同じ */
    private fun operator(n: AbsNodeBinaryOp, a: Ty, b: Ty, op: String): Ty? {
        fun view(t: Ty, trait: String) = operatorView(t, trait)
        fun number(t: Ty) = isNum(t) || isNumber(t)
        if (op == "-" && (n.left as? NodeConst)?.value == 0) return view(b, "Neg")
        if (op == "*" && number(b)) view(a, "Scale")?.let { return it }
        if (op == "*" && number(a)) return view(b, "Scale")
        if (op == "/" && number(b)) view(a, "Scale")?.let { return it }
        val trait = Operators.BINARY[op] ?: return null
        val self = view(a, trait)
        if (self == null) { // @Sub<右辺, 結果>: メンバー sub のオーバーロードの呼び出しとして調べる
            if (recView(a)?.def?.ancestors()?.any { trait in it.node?.operators.orEmpty() } != true) return null
            val member = Operators.MEMBERS.getValue(trait)
            val rec = recView(a)!!
            val (owner, overload) = rec.def.findMember(member)?.takeIf { it.second.overload } ?: return TDyn
            fun typed(t: Ty, at: INode) = TypedNode(t).also { it.pos = at.pos }
            val target = NodeMember(typed(a, n.left), member).also { it.pos = n.pos }
            val f = overloadCall(NodeCall(target, listOf(typed(b, n.right))).also { it.pos = n.pos }, overload, TEnv(null), op)
            if (prune(f) is TDyn) return TDyn
            // 型の本体の T は、左辺の値の型引数にする
            val (left, result) = asFun(subst(f, owner.params.zip(upcast(rec, owner).args).toMap()), n)
            assign(a, left, n.left, "$op の左辺")
            return result
        }
        if (recView(b) == null) return null
        assign(b, self, n.right, "$op の右辺")
        return self
    }

    /** java.lang.Number のような、どの数か分からない型 */
    private fun isNumber(t: Ty) = (prune(t) as? TJava)?.clazz?.let { Number::class.java.isAssignableFrom(it) } == true

    private fun logic(n: NodeLogic, env: TEnv): Ty {
        expect(infer(n.left, env), BOOL, n.left, "${n.op} の左辺")
        // a && b の b は、a が true のときだけ計算する
        expect(infer(n.right, if (n.isAnd) narrowed(n.left, env) else env), BOOL, n.right, "${n.op} の右辺")
        return BOOL
    }

    private fun ordering(n: AbsNodeBinaryOp, env: TEnv, op: String): Ty {
        val a = prune(infer(n.left, env))
        val b = prune(infer(n.right, env))
        if (a is TDyn || b is TDyn) return BOOL
        if (isNum(a) && isNum(b)) return BOOL
        fun text(t: Ty) = isCon(t, "String") || isCon(t, "Char")
        if (text(a) && text(b)) return BOOL
        if (isNumber(a) || isNumber(b)) return BOOL
        if (a is TMeta || b is TMeta) err(n, "$op の型が決まりません（${showTy(a)} と ${showTy(b)}）")
        operatorView(a, Operators.ORD)?.let { self ->
            if (recView(b) != null) { assign(b, self, n.right, "$op の右辺"); return BOOL }
        }
        if (unsure(a) || unsure(b)) known()
        err(n, "$op で比べられない型です: ${showTy(a)} と ${showTy(b)}" + if (recView(a) != null && operatorView(a, Operators.ORD) == null) "（自分の型を比べるには @Ord { impl let compare: … } を実装します）" else "")
    }

    private fun compose(n: NodeCompose, env: TEnv): Ty {
        val l = prune(infer(n.left, env))
        return when {
            l is TDyn -> { infer(n.right, env); TDyn }
            l is TFun -> {
                val c = fresh()
                checkAssign(n.right, TFun(l.r, c), env, "& の右辺")
                TFun(l.p, c)
            }
            isCon(l, "Seq") -> { // Seq は「追記する関数」
                val c = fresh()
                checkAssign(n.right, TFun(l, c), env, "& の右辺")
                TFun((l as TCon).args[0], c)
            }
            l is TMeta -> err(n, "& の左辺の型が決まりません")
            else -> err(n, "& は関数の合成に使います。左辺が関数ではありません: ${showTy(l)}（キーと値の表は #(キー: 値) と書きます）")
        }
    }

    // ---------- . と $ ----------

    /** javaMember が先に推論した、. や $ の左辺の型（同じ式を2回推論しないため）*/
    private val inferred = IdentityHashMap<INode, Ty>()
    private fun inferTarget(n: INode, env: TEnv): Ty = inferred.remove(n) ?: infer(n, env)

    private fun renamed(d: TEnumDef, name: String) = if (d === maybeDef && name == "Fail") "（Maybe.Null に名前が変わりました）" else ""

    private fun member(n: NodeMember, env: TEnv): Ty {
        val t = prune(inferTarget(n.target, env))
        if (t is TDyn) return if (guessing) preludeMember(n) else TDyn
        if (t is TTypeValue) {
            when (val e = t.of) {
                is TypeEntity.Record -> {
                    val i = e.def.fields.indexOfFirst { it.first == n.name }
                    if (i >= 0) {
                        val r = freshRec(e.def)
                        return fn(r, fieldTy(r, i))
                    }
                    e.def.findMember(n.name)?.let { return instantiate(it.second.scheme) }
                    if (javaReceiverClass(TRec(e.def, emptyList()), n.name) != null) return TDyn // Java の親のメソッド
                    if (e.def.unsure()) known()
                    err(n, "${e.def.name} に ${n.name} はありません")
                }
                is TypeEntity.Java -> {
                    javaNs[e.clazz]?.members?.get(n.name)?.let { if (n.typeArgNodes == null) return instantiate(it.scheme) }
                    staticField(e.clazz, n, env)?.let { return it }
                    return methodRef(e.clazz, n, env)
                }
                is TypeEntity.Builtin -> {
                    builtinNs[e.name]?.members?.get(n.name)?.let { return instantiate(it.scheme) }
                    val c = BUILTIN_CLASS[e.name] ?: return TDyn // Int.parseInt などの Java のメソッド
                    staticField(c, n, env)?.let { return it } // Int.MAX_VALUE など
                    return methodRef(c, n, env)
                }
                is TypeEntity.Trait -> {
                    // IPrintable.println など（既定の実装）。値のないメンバーは呼べない
                    if (n.name in e.def.abstracts && n.name !in e.def.defaults) err(n, "${e.def.name}.${n.name} には実装がありません")
                    e.def.ns.members[n.name]?.let { return instantiate(it.scheme) }
                    err(n, "${e.def.name} に ${n.name} はありません")
                }
                is TypeEntity.Enum -> {
                    if (e.def.base?.let { n.name in it.abstracts && n.name in it.properties } == true) err(n, "${e.def.name}.${n.name} には実装がありません")
                    e.def.member(n.name)?.let { return instantiate(it.scheme) }
                    err(n, "${e.def.name} に ${n.name} はありません" + renamed(e.def, n.name))
                }
            }
        }
        val ns = nsOfValue(t) ?: err(n, ".${n.name} を使えるのは型か namespace だけです: ${showTy(t)}")
        return instantiate((ns.members[n.name] ?: err(n, "${ns.name} に ${n.name} はありません")).scheme)
    }

    /**
     * T.m を、1つに決まるならメソッド参照として記録し、その関数型を返す。
     *   <型> を明示したとき … その型に完全一致するメソッド
     *   明示しないとき     … その名前のメソッドが1つだけのとき（実行時の選び方と必ず一致する）
     * 決まらなければ Dyn（実行時に CakeNativeMethod で選ぶ）。
     */
    private fun methodRef(c: Class<*>, n: NodeMember, env: TEnv): Ty {
        val targs = n.typeArgNodes
        val m: Method = if (targs != null) {
            val ps = targs.map { typeFromNode(it, env) }
            c.methods.firstOrNull { m -> m.name == n.name && sameParams(m, ps) } ?: if (ps.any { it is TBroken }) known() else err(n, "${c.simpleName} に ${n.name}(${ps.joinToString(", ") { showTy(it) }}) はありません")
        } else {
            c.methods.filter { it.name == n.name && !it.isBridge }.singleOrNull() ?: return TDyn
        }
        val form = if (Modifier.isStatic(m.modifiers)) RefForm.STATIC else RefForm.RECEIVER_LAST
        val ref = JavaRef(JavaArgs.accessible(m, c), c, form, null)
        // クラスの名前が let（か `クラス` そのもの）で決まっているときだけ、静的な参照にできる
        if (immutableRef(n.target, env)) javaRefs[n] = ref
        return refType(ref)
    }

    /**
     * CLASS.NAME が public static フィールド（enum の定数を含む）なら、その型。
     * 実行時と同じく、namespace のメンバー → static フィールド → メソッド の順に探す。
     */
    private fun staticField(c: Class<*>, n: NodeMember, env: TEnv): Ty? {
        if (n.typeArgNodes != null) return null
        val f = try {
            c.getField(n.name)
        } catch (_: NoSuchFieldException) {
            return null
        }
        if (!Modifier.isStatic(f.modifiers)) return null
        if (immutableRef(n.target, env) && Modifier.isPublic(c.modifiers)) javaFields[n] = JavaField(f, c)
        return javaTy(f.type)
    }

    /** メソッド参照の関数型（引数を1つずつ受け取る） */
    private fun refType(ref: JavaRef): Ty {
        val m = ref.method
        val ps = m.parameterTypes.map { javaTy(it) }
        val ret = returnTy(m)
        return when (ref.form) {
            RefForm.STATIC -> if (ps.isEmpty()) fn(TDyn, ret) else fn(*(ps + ret).toTypedArray()) // unit ~ Math.random
            RefForm.RECEIVER_LAST -> fn(*(ps + javaTy(ref.owner) + ret).toTypedArray())          // レシーバは最後
            RefForm.BOUND -> fn(*(ps + ret).toTypedArray())
        }
    }

    private fun dollar(n: NodeDollar, env: TEnv): Ty {
        if (n.viaSuper) {
            if (n.name == CakeCheck.CARET) { superTy()?.let { caret(it) }; return TDyn }
            superTy()?.let { noteUse(n.pos, n.name, it) }
            return superDollar(n, env)
        }
        val target = n.target ?: return TDyn // self も it もない $x（実行時のエラー）
        val t = prune(inferTarget(target, env))
        if (n.name == CakeCheck.CARET) { caret(t); return TDyn }
        noteUse(n.pos, n.name, t)
        if (t is TDyn || t is TFun) return TDyn
        // T? と Result<T> に共通のメンバー（trait Box）
        builtinBox(t)?.let { b ->
            when (n.name) {
                "get" -> return b.args[0]
                "unwrap" -> return maybe(b.args[0])
                "map" -> return TDyn
            }
        }
        if (t is TEnum) {
            val base = t.def.base
            base?.ns?.members?.get(n.name)?.let { b -> // 共通のメンバー
                if (base.isPropertyHere(n.name)) return open(b.scheme, base.params, t.args)
                b.decl?.let { if (!b.mutable) dollarMembers[n] = DollarMember(it, b.selfChain) }
                return applySelf(b, t, n)
            }
            // それ以外は、どのバリアントか分からない
            if (t.def.variants.values.any { v -> n.name in v.ns.members || v.fields.any { it.first == n.name } } || (!isSeqRec(t) && javaReceiverClass(t, n.name) == null)) return TDyn
        }
        // 型の本体の中で、型の決まっていない値のフィールド（{ value } の it$value など）: その型の値とみなす
        if (t is TMeta) currentSelf?.takeIf { d -> d.fields.any { it.first == n.name } }?.let { d ->
            unify(t, freshRec(d))
            return dollar(n, env)
        }
        // 型の決まっていない値（暗黙の it を使う関数を単独で定義したときなど）: 実行時にまかせる
        if (t is TMeta) { unify(t, TDyn); return TDyn }
        if (t is TRec) {
            val i = t.def.fields.indexOfFirst { it.first == n.name }
            if (i >= 0) {
                t.def.node?.let { recordFields[n] = RecordField(it, i) }
                return fieldTy(t, i)
            }
        }
        // <型> を明示した Java のメソッド: その型に一致するもの
        if (n.typeArgNodes != null) javaReceiverClass(t, n.name)?.let { rc ->
            val ps = n.typeArgNodes.map { typeFromNode(it, env) }
            val m = rc.methods.firstOrNull { it.name == n.name && !Modifier.isStatic(it.modifiers) && sameParams(it, ps) }
                ?: if (ps.any { it is TBroken }) known() else err(n, "${rc.simpleName} に ${n.name}(${ps.joinToString(", ") { showTy(it) }}) はありません")
            if (m.parameterCount == 0) return TDyn
            val ref = JavaRef(JavaArgs.accessible(m, rc), rc, RefForm.BOUND, n.target)
            javaRefs[n] = ref
            return refType(ref)
        }
        if (t is TRec) t.def.findMember(n.name)?.let { (owner, b) ->
            val up = upcast(t, owner)
            if (t.def.ancestors().any { d -> d.isPropertyHere(n.name) }) return open(b.scheme, owner.params, up.args)
            b.decl?.let { if (!b.mutable) dollarMembers[n] = DollarMember(it, b.selfChain) }
            return applySelf(b, if (owner === t.def) t else owner.valueTy(up.args), n)
        }
        if (t !is TRec) nsOfInstance(t)?.members?.get(n.name)?.let { b ->
            // trait の let x@Int のようなメンバー: 値そのもの
            if (t is TTrait && t.def.isProperty(n.name)) {
                traitCalls[n] = TraitCall(t.def, n.name, 1)
                return open(b.scheme, t.def.params, t.args)
            }
            if (t !is TTrait) b.decl?.let { if (!b.mutable) dollarMembers[n] = DollarMember(it, b.selfChain) }
            if (t is TTrait && b.selfChain >= 1) traitCalls[n] = TraitCall(t.def, n.name, b.selfChain)
            return applySelf(b, t, n)
        }
        if (n.typeArgNodes == null && !ownSeqMember(n.name)) seqElem(t)?.let { e ->
            if (n.name in SeqOps.table) {
                if (t !is TRec && t !is TEnum) seqMembers[n] = n.name
                return seqMemberTy(n.name, e, t)
            }
            if (n.name == "iterator") return seqMemberTy(n.name, e, t)
        }
        if (isCon(t, "String") && n.typeArgNodes == null) stringMemberTy(n.name)?.let { return it }
        if (isSeqRec(t) && seqHas(n.name)) return TDyn
        if (runtimeNsHas(t, n.name) || isCon(t, "Seq")) return TDyn // prelude などの namespace のメンバー
        // 引数なしの Java のメソッド（"abc"$length など）は、$ の時点で呼ばれる
        javaReceiverClass(t, n.name)?.let { rc ->
            val m = rc.methods.filter { it.name == n.name && it.parameterCount == 0 && !Modifier.isStatic(it.modifiers) }
            if (m.size == 1) {
                val jc = JavaCall(JavaArgs.accessible(m[0], rc), n.target, emptyList(), returnTy(m[0]))
                javaCalls[n] = jc
                return jc.resultType
            }
            // 引数を取るメソッドが1つだけなら、レシーバを束縛したメソッド参照（obj$m）
            val ms = rc.methods.filter { it.name == n.name && !Modifier.isStatic(it.modifiers) && !it.isBridge }
            if (ms.size == 1 && ms[0].parameterCount > 0) {
                val ref = JavaRef(JavaArgs.accessible(ms[0], rc), rc, RefForm.BOUND, n.target)
                javaRefs[n] = ref
                return refType(ref)
            }
        }
        if (t is TCon || t is TJava || javaReceiverClass(t, n.name) != null) return TDyn // Java のメソッド（型が決まらないもの）
        if (unsure(t)) known()
        err(n, "${showTy(t)} に ${n.name} はありません")
    }

    // ---------- エディタのためのもの（CakeCheck）----------

    /** CakeCheck.CARET という名前を付けた $ の、左辺の型 */
    private val caretTypes = ArrayList<Ty>()
    private var caretFrames = emptyList<Frame>()

    /** 検査中の関数と、それを書いた所の環境 */
    private class Frame(val f: NodeFunction, val env: TEnv, val self: TRecordDef?, val bodySelf: Ty?)
    private val frames = ArrayList<Frame>()
    private val written = IdentityHashMap<NodeFunction, Frame>()

    /** 型注釈のない引数の関数 → 呼び出しで渡した値の型 */
    private val passed = IdentityHashMap<NodeFunction, MutableList<Ty>>()
    private val guessed = IdentityHashMap<NodeFunction, Ty>()

    private fun caret(t: Ty) {
        caretTypes += t
        caretFrames = frames.toList()
    }

    private inline fun inFunction(f: NodeFunction, env: TEnv, body: () -> Unit) {
        if (!guessing) return body()
        frames += Frame(f, env, currentSelf, bodySelf).also { written[f] = it }
        try { body() } finally { frames.removeLast() }
    }

    private fun isClear(t: Ty) = prune(t).let { it !is TDyn && it !is TMeta && it !is TBroken && it !is TFun && it !is TParam && !isCon(it, "Unit") }

    /** 型注釈のない引数の、推測した型。推測できなければ p のまま */
    private fun guess(f: NodeFunction, p: Ty): Ty =
        if (f.paramType != null || prune(p).let { it !is TDyn && it !is TMeta }) p
        else (if (f.paramName == "self") bodySelf else null) ?: guessed[f] ?: p

    private fun calledFunction(target: INode, env: TEnv): INode? = when (target) {
        is NodeFunction -> target
        is NodeVar -> env.find(target.name)?.decl?.init
        is NodeDollar -> dollarMembers[target]?.decl?.init
        is NodeMember -> (nodeTypes[target.target]?.let { prune(it) } as? TNs)?.ns?.members?.get(target.name)?.decl?.init
        else -> null
    }

    /** 検査しない prelude.cake の関数で、値の型が分からないと困るもの（CakeCheck が dataframe を読み込ませる）*/
    private fun preludeMember(n: NodeMember): Ty {
        if (n.name != "readCsv" || (n.target as? NodeVar)?.name != "IO") return TDyn
        return (top.find("DataFrame")?.let { prune(it.scheme.ty) } as? TTypeValue)?.let { fn(TDyn, entityTy(it.of)) } ?: TDyn
    }

    private var rereading = 0

    /** 呼び出し n の値の型 t が分からないとき、渡した値の型を引数の型とみなして、呼ぶ関数を読み直す */
    private fun guessResult(n: NodeCall, env: TEnv, t: Ty): Ty {
        if (rereading >= 2 || isClear(t) || prune(t) is TFun) return t
        val (target, args) = spine(n)
        val fs = generateSequence(calledFunction(target, env) as? NodeFunction) { it.block.children.singleOrNull() as? NodeFunction }.take(args.size).toList()
        val frame = fs.firstOrNull()?.let { written[it] } ?: return t
        val types = fs.indices.map { i -> nodeTypes[args[i]]?.let { prune(it) }?.takeIf { isClear(it) } }
        if (fs.size < args.size || types.all { it == null }) return t
        val before = fs.map { guessed[it] }
        val (self, body) = currentSelf to bodySelf
        currentSelf = frame.self
        bodySelf = frame.bodySelf
        rereading++
        try {
            fs.forEachIndexed { i, f -> types[i]?.let { guessed[f] = it } }
            var r = prune(inferFn(fs[0], frame.env))
            repeat(args.size + if (target is NodeDollar) 1 else 0) { r = (r as? TFun)?.let { prune(it.r) } ?: return t }
            return if (isClear(r)) r else t
        } catch (_: RuntimeException) { // 推測が外れていた
            return t
        } finally {
            rereading--
            fs.forEachIndexed { i, f -> before[i].let { if (it == null) guessed.remove(f) else guessed[f] = it } }
            currentSelf = self
            bodySelf = body
        }
    }

    /** 呼び出し n で渡した値の型を、呼ぶ関数の引数ごとに覚える */
    private fun notePassed(n: NodeCall, env: TEnv) {
        val (target, args) = spine(n)
        var f = calledFunction(target, env)
        for (a in args) {
            if (f !is NodeFunction) return
            if (f.paramType == null) nodeTypes[a]?.let { passed.getOrPut(f as NodeFunction) { ArrayList() } += it }
            f = f.block.children.singleOrNull()
        }
    }

    /** キャレットを囲む関数を、渡された値の型を引数の型とみなして、もう一度調べる */
    private fun guessFromCalls(outer: List<Frame> = caretFrames) {
        val known = outer.associate { it.f to passed[it.f].orEmpty().map { t -> prune(t) }.filter { t -> isClear(t) }.distinct() }.filterValues { it.isNotEmpty() }
        val start = outer.firstOrNull { it.f in known } ?: return
        val (self, body) = currentSelf to bodySelf
        currentSelf = start.self
        bodySelf = start.bodySelf
        try {
            for (i in 0 until minOf(3, known.values.maxOf { it.size })) { // 違う型の値で呼ばれていれば、それぞれで
                for ((f, ts) in known) guessed[f] = ts[minOf(i, ts.lastIndex)]
                infer(start.f, start.env)
                drainBodies()
            }
        } catch (_: RuntimeException) { // 推測が外れていた
        } finally {
            currentSelf = self
            bodySelf = body
        }
    }

    /** super が指す、親の型 */
    private fun superTy(): Ty? {
        val def = currentSelf?.takeIf { it.inherits } ?: return null
        return def.parent?.let { upcast(TRec(def, def.params), it) } ?: def.javaBase?.let { TJava(it) }
    }

    /** キャレットの前の値のメンバー。型が分からなければ null */
    fun caretMembers(): List<CakeCheck.Member>? {
        if (caretTypes.none { isClear(it) }) guessFromCalls()
        val ts = caretTypes.map { prune(it) }.filter { isClear(it) }.distinct()
        if (ts.isEmpty()) return null
        return ts.flatMap { membersOf(it) }.distinctBy { it.name }
    }

    /** $名前 と [名前: 値] の位置と名前 → 左の値の型（同じ所を、違う型で何度か調べることもある）*/
    private val usedOn = LinkedHashMap<Pair<SourcePos, String>, MutableList<Ty>>()
    private val usedIn = HashMap<Pair<SourcePos, String>, List<Frame>>()

    private fun noteUse(pos: SourcePos?, name: String, t: Ty) {
        if (!guessing || pos == null) return
        usedOn.getOrPut(pos to name) { ArrayList() } += t
        usedIn[pos to name] = frames.toList()
    }

    /** メンバーを使っている所と、左の値の型。型の分からない所は入れない */
    fun memberUses(): List<CakeCheck.Use> {
        fun unclear(k: Pair<SourcePos, String>) = usedOn.getValue(k).none { isClear(it) }
        repeat(2) { // 渡した値から分かった型で、その先の型も分かることがある
            val tried = HashSet<NodeFunction>()
            for (k in usedOn.keys.toList()) if (unclear(k)) usedIn[k]?.takeIf { it.isNotEmpty() && tried.add(it.last().f) }?.let { guessFromCalls(it) }
        }
        return usedOn.mapNotNull { (k, ts) ->
            val owners = ts.map { prune(it) }.filter { isClear(it) }.flatMap { owners(it, k.second) }.distinct()
            if (owners.isEmpty()) null else CakeCheck.Use(k.first.file, k.first.line, k.first.col, k.second, owners)
        }
    }

    /** 型 t の値のメンバー name を探す型の並び（自分、trait、親の順）。どのバリアントか分からない enum の値なら、バリアントごとに */
    private fun owners(t: Ty, name: String): List<List<CakeCheck.Owner>> {
        fun of(d: TTraitDef) = CakeCheck.Owner(d.name, d.node?.pos)
        fun of(d: TEnumDef) = CakeCheck.Owner(d.name, d.node?.pos)
        fun chain(d: TRecordDef) = d.ancestors().flatMap { x -> listOf(x.baseOf?.let { of(it) } ?: CakeCheck.Owner(x.name, x.node?.pos)) + x.traits.map { of(it) } + listOfNotNull(x.enumOf?.let { of(it) }) }.toList()
        val seq = if (seqElem(t) != null) listOf(CakeCheck.Owner("Seq", null)) else emptyList()
        return when {
            t is TRec -> listOf(chain(t.def) + seq)
            t is TEnum -> {
                val common = listOf(of(t.def)) + t.def.base?.traits.orEmpty().map { of(it) }
                val own = t.def.variants.values.filter { v -> name in v.ns.members || v.fields.any { it.first == name } }
                if (own.isEmpty() || t.def.base?.let { name in it.ns.members } == true) listOf(common + seq) else own.map { chain(it) }
            }
            t is TTrait -> listOf(listOf(of(t.def)))
            t is TJava -> listOf(listOf(CakeCheck.Owner(t.clazz.simpleName, null)) + seq)
            t is TCon -> listOf(listOf(CakeCheck.Owner(t.name, null)) + seq)
            else -> emptyList()
        }
    }

    /** 型 t の値に $ で付けられる名前。型は、実際に付けてみて調べる */
    private fun membersOf(t: Ty): List<CakeCheck.Member> {
        val found = LinkedHashMap<String, CakeCheck.Member>()
        fun add(names: Iterable<String>, owner: String, field: Boolean = false) {
            for (name in names) if (name !in found && (name[0].isLetter() || name[0] == '_')) {
                val ty = probe { try { dollar(NodeDollar(TypedNode(t), name), root) } catch (_: RuntimeException) { TDyn } } ?: continue
                // 型引数の決まらないものは、宣言に書いた名前で出す
                val b = if ("?" in showTy(ty)) recView(t)?.def?.findMember(name)?.second else null
                found[name] = CakeCheck.Member(name, showTy(b?.let { dropSelf(it.scheme.ty, maxOf(1, it.selfChain)) } ?: ty), owner, field)
            }
        }
        // self を受け取るものと、値のメンバー。T.make のような関数や、中の型は除く
        fun ns(ns: NsInfo?, property: (String) -> Boolean = { false }) =
            ns?.members?.filter { (k, b) -> property(k) || b.selfChain > 0 || takesSelf(b.scheme.ty, t) }?.keys?.toList().orEmpty()

        if (builtinBox(t) != null) add(listOf("get", "unwrap", "map"), showTy(t))
        recView(t)?.let { r ->
            if (t is TRec) add(r.def.fields.map { it.first }, r.def.name, true)
            for (d in r.def.ancestors()) add(ns(d.ns) { d.isPropertyHere(it) }, d.name)
        }
        if (t is TTrait) { add(t.def.abstracts.keys.toList(), t.def.name); add(ns(t.def.ns), t.def.name) }
        if (seqElem(t) != null) {
            add(ns(builtinNs["Seq"]), "Seq")
            add(SeqOps.table.keys, "Seq")
            add(runtimeNames(seq(TDyn)), "Seq")
        } else if (t is TCon || t is TJava) {
            add(ns(nsOfInstance(t)), showTy(t))
            if (isCon(t, "String")) add(listOf("chars", "splitBy", "padStart", "padEnd", "replaceAll"), "String")
            add(runtimeNames(t), showTy(t))
        }
        val classes = when (t) {
            is TCon -> if (t.name == "Seq" || t.name == "Unit") emptyList() else listOfNotNull(classOfStatic(t))
            is TJava -> listOf(t.clazz)
            else -> recView(t)?.def?.javaSupers().orEmpty()
        }
        for (c in classes) for ((name, ms) in c.methods.filter { !Modifier.isStatic(it.modifiers) && !it.isBridge && !it.isSynthetic }.groupBy { it.name }.toSortedMap()) {
            if (name in found || name in HIDDEN_METHODS) continue
            val m = ms.minBy { it.parameterCount }
            val ps = m.parameterTypes.map { showTy(javaTy(it)) }
            found[name] = CakeCheck.Member(name, (ps + showTy(returnTy(m))).joinToString(" -> ") + if (ms.size > 1) " など" else "", c.simpleName, false)
        }
        return found.values.toList()
    }

    /** t の値を受け取れる所のある関数か（let isOpen@Self -> Bool: match { … } のように、self という名前のないもの）*/
    private fun takesSelf(f: Ty, t: Ty): Boolean {
        var x = prune(f)
        while (x is TFun) {
            val p = prune(x.p)
            if (p is TRec && p.def === recView(t)?.def || p is TEnum && t is TEnum && p.def === t.def || p is TTrait && t is TTrait && p.def === t.def) return true
            x = prune(x.r)
        }
        return false
    }

    private fun dropSelf(t: Ty, k: Int): Ty = (prune(t) as? TFun)?.let { if (k <= 1) it.r else TFun(it.p, dropSelf(it.r, k - 1), it.inline) } ?: t

    /** Kotlin や標準ライブラリが、実行時の型に付けた名前 */
    private fun runtimeNames(t: Ty): List<String> {
        val r = rt ?: return emptyList()
        val x = prune(t)
        val ns = when {
            x is TCon && x.name == "Seq" -> CakeSeq.Type.namespace(r)
            x is TCon -> r.classNamespace(BUILTIN_CLASS[x.name] ?: return emptyList())
            x is TJava -> r.classNamespace(x.clazz)
            else -> return emptyList()
        }
        try { ns.find(r, CakeCheck.CARET) } catch (_: Exception) {} // まだ読み込んでいない本体を読み込む
        return ns.scope.localNames().filter { it != "Self" }
    }

    /**
     * (line, col) にある名前 name の型。$name と .name は、記号の位置で探す。
     * 関数 { x, y | … } の位置なら、param 番目（0 から）の引数の型
     */
    fun typeAt(file: String, line: Int, col: Int, name: String, param: Int): String? {
        val at = SourcePos(file, line, col)
        var found: Ty? = null
        for ((n, t) in nodeTypes) {
            if (n.pos != at) continue
            val hit = when (n) {
                is NodeVar -> param < 0 && n.name == name
                is NodeDollar -> param < 0 && n.name == name
                is NodeMember -> param < 0 && n.name == name
                is NodeVarDecl -> param < 0 && n.name == name
                is NodeFunction -> param >= 0
                else -> false
            }
            if (!hit) continue
            found = if (n is NodeVarDecl) declTypes[n] ?: t else t
            if (prune(found) !is TDyn) break
        }
        if (param >= 0) {
            repeat(param) { found = (found?.let { prune(it) } as? TFun)?.r }
            found = (found?.let { prune(it) } as? TFun)?.p
        }
        return found?.let { prune(it) }?.takeIf { it !is TBroken && it !is TMeta }?.let { showTy(it) }
    }

    /** super$m: 囲んでいる型の親のメンバーか、親の Java のメソッド（どちらも、上書きする前のもの）*/
    private fun superDollar(n: NodeDollar, env: TEnv): Ty {
        infer(n.target!!, env)
        val def = currentSelf?.takeIf { it.inherits } ?: if (currentSelf?.unsure() == true) known() else err(n, "super は、親のある型の本体の中でのみ使えます")
        def.parent?.let { p ->
            val up = upcast(TRec(def, def.params.map { TDyn }), p)
            val i = p.fields.indexOfFirst { it.first == n.name }
            if (i >= 0) return fieldTy(up, i)
            p.findMember(n.name)?.let { (owner, b) ->
                val rec = upcast(up, owner)
                if (n.name in owner.abstracts) err(n, "Super の ${n.name} には実装がありません")
                if (p.ancestors().any { d -> d.isPropertyHere(n.name) }) return open(b.scheme, owner.params, rec.args)
                b.decl?.let { if (!b.mutable) dollarMembers[n] = DollarMember(it, b.selfChain) }
                return applySelf(b, owner.valueTy(rec.args), n)
            }
            if (isSeqRec(up) && seqHas(n.name)) return TDyn
        }
        val m = superMethods(def, n).singleOrNull() ?: return TDyn
        if (m.parameterCount == 0) {
            javaCalls[n] = JavaCall(m, n.target, emptyList(), returnTy(m), def)
            return returnTy(m)
        }
        return fn(*(m.parameterTypes.map { javaTy(it) } + returnTy(m)).toTypedArray())
    }

    /** super$m で呼べる、親の Java のメソッド */
    private fun superMethods(def: TRecordDef, n: NodeDollar): List<Method> {
        val ms = def.javaBase?.let { JavaInherit.methods(it) }.orEmpty().filter { it.name == n.name }
        if (ms.isEmpty()) err(n, "Super に ${n.name} はありません")
        return ms.filter { !Modifier.isAbstract(it.modifiers) }.ifEmpty { err(n, "Super の ${n.name} には実装がありません") }
    }

    /** (args…) ~ super$m（m は親の Java のメソッド）。Cake のメンバーなら null（普通の呼び出し）*/
    private fun superCall(n: NodeCall, t: NodeDollar, env: TEnv): Ty? {
        val def = currentSelf?.takeIf { it.inherits } ?: return null
        val p = def.parent
        if (t.typeArgNodes != null || p != null && (p.fields.any { it.first == t.name } || p.findMember(t.name) != null ||
                isSeqRec(TRec(p, emptyList())) && seqHas(t.name))) return null
        val ms = superMethods(def, t).filter { it.parameterCount == n.args.size }
        if (ms.isEmpty()) return null
        infer(t.target!!, env)
        nodeTypes[t] = TDyn
        val classes = argClasses(n.args, env)
        val known = classes.filterNotNull()
        // 1つしかなければ、引数の型が分からなくても決まる（引数は実行時に検査する）
        val m = if (ms.size == 1 && known.size < classes.size) ms[0] else if (known.size < classes.size) null else pick(ms, known)
        checkFns(n.args, m, env)
        if (m == null) return TDyn
        return returnTy(m).also { javaCalls[n] = JavaCall(m, t.target, n.args, it, def) }
    }

    /** obj$m: self が最後の関数なら残りの引数を待つ関数、そうでなければ obj を渡した結果 */
    private fun applySelf(b: Binding, objTy: Ty, n: INode): Ty {
        var t = instantiate(b.scheme)
        if (b.selfChain >= 2) {
            val ps = ArrayList<Pair<Ty, Boolean>>()
            repeat(b.selfChain - 1) {
                val inline = (prune(t) as? TFun)?.inline == true
                val (p, r) = asFun(t, n)
                ps += p to inline
                t = r
            }
            val (self, r) = asFun(t, n)
            assign(objTy, self, n, "self")
            return ps.foldRight(ownSelf(r, objTy)) { (p, inline), acc -> TFun(p, acc, inline) }
        }
        val (p, r) = asFun(t, n)
        assign(objTy, p, n, "self")
        return ownSelf(r, objTy)
    }

    /** 推測した既定の実装の戻り値が Self なら、trait ではなく、実装した型にする */
    private fun ownSelf(r: Ty, objTy: Ty): Ty =
        if (!guessing) r else recView(objTy)?.def?.ancestors()?.flatMap { it.traits }?.fold(r) { x, d -> substSelf(x, d, objTy) } ?: r

    // ---------- 分解 ----------

    private fun destructure(n: NodeDestructure, env: TEnv): Ty {
        val t = prune(infer(n.init, env))
        fun bind(name: String, ty: Ty) {
            if (name != "_") declare(env, name, Binding(Scheme(emptyList(), ty), n.mutable), n)
        }
        when {
            t is TRec -> {
                val size = t.def.ownCount // 継承したフィールドは分解しない
                if (size != n.names.size) err(n, "${t.def.name} のフィールドは $size 個ですが、名前が ${n.names.size} 個あります")
                n.names.forEachIndexed { i, nm -> bind(nm, fieldTy(t, i)) }
            }
            isCon(t, "Seq") -> {
                val e = (t as TCon).args[0]
                val first = n.names.first()
                val last = n.names.last()
                when {
                    first.startsWith('_') && !last.startsWith('_') -> {
                        if (first.length > 1) bind(first.drop(1), t)
                        n.names.drop(1).forEach { bind(it, e) }
                    }
                    last.startsWith('_') && !first.startsWith('_') -> {
                        if (last.length > 1) bind(last.drop(1), t)
                        n.names.dropLast(1).forEach { bind(it, e) }
                    }
                    // (a, _mid, z): 真ん中に残りが入る
                    n.names.count { it.startsWith('_') } == 1 -> n.names.forEach {
                        if (!it.startsWith('_')) bind(it, e) else if (it.length > 1) bind(it.drop(1), t)
                    }
                    else -> err(n, NodeDestructure.NO_REST)
                }
            }
            t is TDyn -> n.names.forEach { bind(it.removePrefix("_").ifEmpty { "_" }, TDyn) }
            else -> err(n, "分解できない型です: ${showTy(t)}")
        }
        return t
    }

    // ---------- 式 ----------

    /** 式の型を推論し、結果を nodeTypes に残す */
    fun infer(n: INode, env: TEnv): Ty {
        val before = brokenSeen
        var t = try {
            inferRaw(n, env)
        } catch (e: CakeError) {
            report(e)
            failed(n, env)
        } catch (e: RuntimeException) {
            // エラーのある宣言のせいで、そろっていないものに触れた
            if (errors.isEmpty() || probing > 0) throw e
            failed(n, env)
        }
        if (brokenSeen > before && prune(t) is TDyn) t = broken()
        nodeTypes[n] = t
        return t
    }

    private fun failed(n: INode, env: TEnv): Ty {
        patch(n, env)
        if (n is NodeImpl) currentSelf?.incomplete = true
        return broken()
    }

    /** 型の分かっている値。演算子を、メンバーの呼び出しに直して調べるときに使う */
    private class TypedNode(val type: Ty) : INode {
        override fun eval(runtime: CakeRuntime): Any = throw IllegalStateException()
    }

    private fun inferRaw(n: INode, env: TEnv): Ty = when (n) {
        is TypedNode -> n.type
        is NodeConst -> when (n.value) {
            is Int -> INT
            is Double -> DOUBLE
            is String -> STRING
            is Boolean -> BOOL
            is Long -> LONG
            is Float -> FLOAT
            Unit -> UNIT
            else -> TDyn
        }
        is NodeBlock -> checkBlock(n.children, env)
        is NodeVar -> {
            val b = (if (n.findRoot) root.find(n.name) else env.find(n.name))
                ?: err(n, if (n.name == "Self") "Self は型の namespace の中でのみ使えます" else "未定義の変数: ${n.name}" + (if (n.name == Matrices.TYPE) "（${Matrices.HINT}）" else "") + if (n.name in setOf("fail", "Fail", "failable")) "（なくなりました。Maybe.Null を使ってください）" else "")
            n.typeArgs?.forEach { typeFromNode(it, env) }
            if (n.typeArgs != null || b.overload) TDyn else instantiate(b.scheme)
        }
        is NodeQuestion -> question(n, env)
        is NodeGetter -> {
            val a = prune(infer(n.left, env))
            val i = infer(n.right, env)
            // At を実装した型（Dict など）
            recView(a)?.let { r ->
                val t = r.def.ancestors().firstNotNullOfOrNull { d -> d.traits.firstOrNull { it.name == "At" && it.node?.operators == true } } ?: return@let
                val at = traitView(r, t)
                assign(i, at.args[0], n.right, "# のキー")
                return at.args[1]
            }
            val e = seqElem(a)
            if (e != null) assign(i, INT, n.right, "# の番号")
            // 範囲外は例外。Java の配列は null（unit になる）を含むので、型を決めない
            if (e != null && !(a is TJava && a.clazz.isArray)) e else TDyn
        }
        is NodeSeq -> seq(common(n.items.map { infer(it, env) }))
        is NodeMod -> arith(n, env, "%")
        is NodeVarDecl -> varDecl(n, env)
        is NodeAssign -> {
            val b = env.find(n.name) ?: run { soft { err(n, "未定義の変数: ${n.name}") }; brokenBinding() }
            if (!b.mutable) soft { err(n, "let には再代入できません: ${n.name}") }
            checkAssign(n.valueNode, b.scheme.ty, env, n.name, Conv.WIDEN)
            b.scheme.ty
        }
        is NodeFunction -> inferFn(n, env)
        is NodeCall -> {
            val t = try { inferCall(n, env) } catch (e: CakeError) { noteInline(n, env, null); throw e }
            noteInline(n, env, t)
            if (guessing) { notePassed(n, env); guessResult(n, env, t) } else t
        }
        is NodeReturn -> {
            val f = env.fn ?: err(n, "return は引数付きの関数 { x | ... } の中でのみ使えます")
            n.value?.let { results[it] = f.ret }
            when (val v = n.value) {
                null -> expect(UNIT, f.ret, n, "return の値")
                is NodeFunction -> checkFn(v, f.ret, env)
                else -> assign(infer(v, env), f.ret, v, "return の値")
            }
            fresh() // return の式自体は値を持たない
        }
        is NodePlus -> arith(n, env, "+")
        is NodeMinus -> arith(n, env, "-")
        is NodeTimes -> arith(n, env, "*")
        is NodeDiv -> arith(n, env, "/")
        is NodeLt -> ordering(n, env, "<")
        is NodeGt -> ordering(n, env, ">")
        is NodeLe -> ordering(n, env, "<=")
        is NodeGe -> ordering(n, env, ">=")
        is NodeEq, is NodeNeq -> {
            infer(n.left, env); infer(n.right, env)
            BOOL
        }
        is NodeCompose -> compose(n, env)
        is NodeLogic -> logic(n, env)
        is NodeCopy -> {
            val s = fresh()
            val t = copyType(n, s, env)
            TFun(s, t)
        }
        is NodeNestedCopy -> copyType(n.copy, TDyn, env)
        is NodeTuple -> err(n, "タプル (a, b, ...) は ~ の左辺でのみ使えます")
        is NodeMember -> member(n, env)
        is NodeDollar -> dollar(n, env)
        is NodeDestructure -> destructure(n, env)
        is NodeRecordType -> recordType(n, env)
        is NodeTrait -> traitType(n, env)
        is NodeImpl -> implBlock(n, env)
        is NodeEnum -> enumType(n, env)
        is NodeDollarSubject -> {
            // $x の左辺: self に x があれば self、なければ it（静的に決まらなければ実行時に）
            val st = infer(n.self, env)
            if (n.name == CakeCheck.CARET) { caret(st); return infer(n.it, env) }
            when (staticHasMember(st, n.name)) {
                true -> { subjectChoice[n] = 0; st }
                false -> { subjectChoice[n] = 1; infer(n.it, env) }
                null -> { infer(n.it, env); TDyn }
            }
        }
        is NodeMatch -> {
            val s = fresh()
            TFun(s, matchType(n, s, env))
        }
        is NodePatternDecl -> {
            val t = infer(n.init, env)
            checkPattern(n.pattern, t, env, n, inLet = true)
            t
        }
        is NodeNamespace -> namespace(n, env)
        is NodeUse -> {
            val idx = program.useTarget[n] ?: err(n, "use の読み込み先が分かりません: ${n.path}")
            if (checkedFiles.add(program.files[idx].key)) checkBlock(program.files[idx].ast.children, env)
            UNIT
        }
        is NodeClassRef -> {
            val c = loadClass(n.className, n.pos)
            TTypeValue(TypeEntity.Java(c, n.paramNodes?.map { typeFromNode(it, env) }))
        }
        is NodeTypeExpr -> TDyn
        else -> rules[n.javaClass]?.invoke(n, this, env) ?: TDyn // 型規則のないノードは Dyn
    }

    private fun varDecl(n: NodeVarDecl, env: TEnv): Ty {
        if (n.typeArgs.isNotEmpty()) {
            // オーバーロード（let f<Int>: …）: 型引数ごとに別の値。名前の値は Dyn
            val key = n.typeArgs.map { typeFromNode(it, env) }
            val prev = env.vars[n.name]
            if (prev != null && !prev.overload) err(n, "オーバーロード変数と通常の変数は同時に宣言できません")
            val b = prev ?: Binding(Scheme(emptyList(), TDyn), false, overload = true).also { env.vars[n.name] = it }
            val cand = b.cands.firstOrNull { it.decl === n } ?: OverloadCand(n, key, null).also { b.cands += it }
            val declared = cand.scheme ?: n.typeAnn?.let { declScheme(n, env) }
            if (declared != null) {
                val t = instantiate(declared).let { d -> if (n.operator == null) d else subst(d, currentSelf?.params.orEmpty().associateWith { TDyn }) }
                checkAssign(n.init, t, env, n.name, Conv.WIDEN)
                cand.scheme = declared
            } else {
                cand.scheme = Scheme(emptyList(), infer(n.init, env))
            }
            return TDyn
        }
        // 親のある型の本体: 親のメンバーは impl let で上書きする
        val owner = currentSelf?.takeIf { env.vars === it.ns.members }
        if (owner != null && !n.impl && owner.inherits && (owner.parent?.findMember(n.name) != null ||
                owner.javaBase?.let { c -> JavaInherit.methods(c).any { it.name == n.name } } == true))
            err(n, "${n.name} は ${owner.parent?.name ?: owner.javaParent?.simpleName} のメンバーなので impl を付けてください")
        if (owner != null && n in owner.direct) return overrideDecl(n, owner, env)
        return plainDecl(n, env)
    }

    /** 引数 k 番目（1 から）が self の関数の型 t の、self の型を to に、戻り値の型を ret（あれば）にしたもの */
    private fun withSelf(t: Ty, k: Int, to: Ty, ret: Ty? = null): Ty {
        val f = prune(t) as? TFun ?: return t
        return if (k <= 1) TFun(to, ret ?: f.r) else TFun(f.p, withSelf(f.r, k - 1, to, ret), f.inline)
    }

    /** 親のメンバーか Java のメソッドを上書き（実装）する impl let */
    private fun overrideDecl(d: NodeVarDecl, def: TRecordDef, env: TEnv): Ty {
        if (d.typeArgs.isNotEmpty()) err(d, "impl let ${d.name} には型引数（オーバーロード）を付けられません")
        d.matchAsFunction()
        val selfRec = TRec(def, def.params)
        val inner = def.valueTy(def.params.map { TDyn })
        val found = def.parent?.findMember(d.name)
        val whose: String
        val chain: Int
        val t: Ty                  // 親のメンバーの型（この型の型引数で書いたもの）
        val rest: List<TParam>     // 親のメンバー自身の型引数
        val full: Boolean          // 戻り値の型も決まっているか（型を書いていないメンバーは、推論しただけ）
        if (found != null) {
            val (o, b) = found
            if (b.overload) err(d, "オーバーロードした ${d.name} は上書きできません")
            whose = o.name
            chain = b.selfChain
            t = subst(b.scheme.ty, o.params.zip(upcast(selfRec, o).args).toMap())
            rest = b.scheme.params.filter { it !in o.params }
            full = d.name in o.abstracts || o.ancestors().any { a -> a.traits.any { d.name in it.ns.members } || a.ns.members[d.name]?.decl?.typeAnn != null } || b.decl == null
            b.decl?.let { overridden += it }
        } else {
            val m = def.javaPlan!!.methodOf[d]!!
            whose = m.declaringClass.simpleName
            chain = m.parameterCount + 1
            fun ty(c: Class<*>, g: java.lang.reflect.Type): Ty { // T は、@Comparator<String> のように書いた型引数
                val tv = g as? java.lang.reflect.TypeVariable<*> ?: return javaTy(c)
                val args = def.ancestors().firstNotNullOfOrNull { it.javaArgs[m.declaringClass] } ?: return javaTy(c)
                return m.declaringClass.typeParameters.indexOfFirst { it == tv }.let { args.getOrNull(it) } ?: javaTy(c)
            }
            val ps = m.parameterTypes.indices.map { ty(m.parameterTypes[it], m.genericParameterTypes.getOrElse(it) { _ -> m.parameterTypes[it] }) }
            t = fn(*(ps + inner + (if (m.returnType == Void.TYPE) TDyn else ty(m.returnType, m.genericReturnType))).toTypedArray())
            rest = emptyList()
            full = true
        }
        val expected = if (chain >= 1) withSelf(t, chain, inner) else t
        fun mismatch(actual: Ty): Nothing =
            err(d, "${d.name}: 型が合いません（$whose の型: ${showTy(if (chain >= 1) withSelf(t, chain, TCon("Self")) else t)}、impl の型: ${d.typeAnn ?: showTy(if (chain >= 1) withSelf(actual, chain, TCon("Self")) else actual)}）")
        if (found != null && selfChainOfInit(d.init) != chain)
            err(d, "${d.name}: self までの引数の数が、$whose の ${d.name} と違います")
        if (d.typeAnn != null) {
            plainDecl(d, env)
            val actual = instantiate(env.vars[d.name]!!.scheme)
            if (!conforms(actual, expected, d)) mismatch(actual)
        } else {
            if (env.vars[d.name]?.forward == true) env.vars.remove(d.name)
            val context = if (full || chain == 0) expected else withSelf(expected, chain, inner, fresh())
            checkAssign(d.init, context, env, d.name)
            if (context !== expected && !conforms(context, expected, d)) mismatch(context)
            val outer = if (chain >= 1) withSelf(t, chain, def.valueTy(def.params)) else t
            declare(env, d.name, Binding(Scheme(def.params + rest, outer), false, selfChainOfInit(d.init), d), d)
            nodeTypes[d] = expected
        }
        def.implDecls[d.name] = d
        return expected
    }

    /** 本体を検査する前に: Super と、Java のメソッドの実装を決める */
    private fun prepareInherit(def: TRecordDef, body: INode?, env: TEnv) {
        def.parent?.let { def.ns.members["Super"] = Binding(Scheme(emptyList(), TTypeValue(it.entity)), false) }
            ?: def.javaParent?.let { def.ns.members["Super"] = Binding(Scheme(emptyList(), TTypeValue(TypeEntity.Java(it, null))), false) }
        val decls = JavaInherit.directDecls(body)
        if (def.inherits) def.direct = java.util.Collections.newSetFromMap(IdentityHashMap<NodeVarDecl, Boolean>()).also { s -> s += decls.filter { it.impl } }
        val nsEnv = TEnv(env, vars = def.ns.members, prefix = def.ns.name + ".")
        val blocks = (body as? NodeBlock)?.children.orEmpty().filterIsInstance<NodeImpl>().mapNotNull { b ->
            val tv = probe { prune(infer(b.trait, nsEnv)) } ?: return@mapNotNull null // エラーは @ のところで
            ((tv as? TTypeValue)?.of as? TypeEntity.Java)?.clazz?.let { c ->
                JavaInherit.implementError(c)?.let { err(b.trait, it) }
                javaTypeArgs(def, c, b.args, env, b.trait)
                c to b.body.children.filterIsInstance<NodeVarDecl>()
            }
        }
        if (!def.inherits && blocks.isEmpty()) return
        val up = def.parent?.ancestors()?.toList().orEmpty()
        val plan = JavaInherit.plan(def.javaBase, up.flatMap { it.javaIfaces }, up.flatMap { it.javaPlan?.keys.orEmpty() }.toSet(), blocks,
            if (def.inherits) decls else emptyList(), def.parent?.name ?: def.javaParent?.simpleName ?: "",
            def.baseOf != null, def.parent?.javaPlan?.missing.orEmpty()) { def.parent?.findMember(it) != null }
        plan.error?.let { (n, msg) -> err(n ?: def.node, msg) }
        def.javaPlan = plan
        def.javaIfaces += plan.ifaces
    }

    private fun javaTypeArgs(def: TRecordDef, c: Class<*>, args: List<TypeExpr>, env: TEnv, n: INode) {
        if (args.isEmpty()) return
        if (args.size != c.typeParameters.size) err(n, "${c.simpleName} の型引数は ${c.typeParameters.size} 個です")
        val envT = TEnv(env, typeParams = env.typeParams + def.params.associateBy { it.name })
        def.javaArgs[c] = args.map { if (it is TypeExpr.Name && it.path == listOf("Self")) def.valueTy(def.params) else resolveType(it, envT) }
    }

    private fun plainDecl(n: NodeVarDecl, env: TEnv): Ty {
        val ann = n.typeAnn
        if (ann != null && env.vars[n.name]?.forward == true) env.vars.remove(n.name)
        if (ann != null) {
            val s = hoisted.remove(n) ?: (try { declScheme(n, env) } catch (e: CakeError) {
                report(e)
                patch(n, env)
                // 型は分からないが、中は調べる
                infer(n.init, TEnv(env, typeParams = env.typeParams + n.typeParams.associateWith { param(it) }))
                return TBroken
            }).also {
                declare(env, n.name, Binding(it, n.mutable, selfChainOfInit(n.init), n), n)
            }
            val envT = TEnv(env, typeParams = env.typeParams + s.params.associateBy { it.name })
            checkAssign(n.init, s.ty, envT, n.name, Conv.WIDEN)
            declTypes[n] = s.ty
            return s.ty
        }
        val prev = declName
        declName = env.prefix + n.name
        val t0 = try { infer(n.init, env) } finally { declName = prev }
        // var の初期値が enum のバリアントなら、変数の型は enum（ほかのバリアントも代入できる）
        val t = if (n.mutable) enumView(t0) ?: t0 else t0
        if (env.vars[n.name]?.forward == true) env.vars.remove(n.name)
        declare(env, n.name, Binding(Scheme(emptyList(), t), n.mutable, selfChainOfInit(n.init), n), n)
        declTypes[n] = t
        return t
    }

    private fun recordType(n: NodeRecordType, env: TEnv): Ty {
        val def = TRecordDef(declName ?: "<anonymous>")
        def.node = n
        recordDefs[n] = def
        // フィールドの型に出てくる A! が、このレコード型の型引数になる
        val names = LinkedHashSet<String>()
        for ((_, typeNode) in n.fields) if (typeNode is NodeTypeExpr) names += typeNode.type.typeParamNames()
        n.parent?.typeArgs?.forEach { names += it.typeParamNames() }
        for (nm in names) def.params += param(nm)
        val fieldEnv = TEnv(env, typeParams = env.typeParams + def.params.associateBy { it.name })
        for ((name, typeNode) in n.fields) def.fields += name to fieldType(typeNode, fieldEnv)
        def.ownCount = def.fields.size
        n.parent?.let { if (!soft { parentOf(def, n, it, env, fieldEnv) }) def.incomplete = true }
        if (!soft { fieldImpls(def, n, env) }) def.incomplete = true
        // 本体は、型の名前が宣言されてから検査する（本体から型の名前を使えるように）
        n.body?.let { pendingBodies += Triple(def, it, env) } ?: run { if (n.parent != null && !soft { prepareInherit(def, null, env) }) def.incomplete = true; checkFieldTraits(def) }
        return TTypeValue(TypeEntity.Record(def))
    }

    /** フィールドなどの型。間違っていれば知らせて、TBroken にする */
    private fun fieldType(n: INode, env: TEnv): Ty {
        var t: Ty = TBroken
        soft { t = typeFromNode(n, env) }
        return t
    }

    /** <- U[式, …]: 親を決め、引数を検査し、親のフィールドを受け継ぐ */
    private fun parentOf(def: TRecordDef, n: NodeRecordType, p: ParentRef, env: TEnv, fieldEnv: TEnv) {
        val tv = prune(infer(p.type, env))
        val own = def.fields.toList()
        // 引数を検査する: fn は、自分のフィールドの値を受け取る関数
        fun checkArgs(check: (List<INode>, TEnv) -> Unit) {
            var last: INode = p.fn
            while (last is NodeFunction) last = last.block.children.single()
            if (last is NodeCall) superArgChecks[last] = check else check(emptyList(), env)
            val ps = own.map { it.second }.ifEmpty { listOf(UNIT) }
            checkFn(p.fn, fn(*(ps + TDyn).toTypedArray()), env)
        }
        val e = (tv as? TTypeValue)?.of
        when {
            e is TypeEntity.Record && e.def.enumOf == null -> {
                val d = e.def
                subclassed += d
                if ((p.type as? NodeVar)?.let { env.find(it.name)?.mutable } == true) err(p.type, "<- の親は let で定義した型でなければなりません")
                if (p.args.size != d.ownCount) err(p.type, "${d.name} のフィールドは ${d.ownCount} 個ですが、引数が ${p.args.size} 個あります")
                val targs: List<Ty> = when {
                    p.typeArgs.isEmpty() -> d.params.map { fresh() } // 引数の型から決める
                    p.typeArgs.size == d.params.size -> p.typeArgs.map { resolveType(it, fieldEnv) }
                    d.params.isEmpty() -> err(p.type, "${d.name} に型引数は付けられません")
                    else -> err(p.type, "${d.name} の型引数は ${d.params.size} 個です")
                }
                val rec = TRec(d, targs)
                for ((name, ty) in own) {
                    val i = d.fields.indexOfFirst { it.first == name }
                    sharedFieldError(name, d.name, i, p.args)?.let { err(p.type, it) }
                    if (i >= 0 && !unify(ty, fieldTy(rec, i)))
                        err(p.type, "フィールド $name の型が、親の ${d.name} と違います（${d.name}: ${showTy(fieldTy(rec, i))}、実際: ${showTy(ty)}）")
                    if (d.findMember(name) != null) err(p.type, "フィールド $name は、${d.name} のメンバーと名前が重複しています")
                }
                checkArgs { args, argEnv -> args.forEachIndexed { i, a -> checkAssign(a, fieldTy(rec, i), argEnv, "${d.name}.${d.fields[i].first}", Conv.WIDEN) } }
                targs.forEach { dynify(it) }
                def.parent = d
                def.parentArgs = targs
                d.fields.forEachIndexed { i, (name, _) -> if (own.none { it.first == name }) def.fields += name to fieldTy(rec, i) }
            }
            e is TypeEntity.Java -> {
                val c = e.clazz
                JavaInherit.extendError(c)?.let { err(p.type, it) }
                javaTypeArgs(def, c, p.typeArgs, fieldEnv, p.type)
                val ks = JavaInherit.constructors(c).filter { it.parameterCount == p.args.size }
                if (ks.isEmpty()) err(p.type, "${c.simpleName} に、引数が ${p.args.size} 個のコンストラクタはありません")
                checkArgs { args, argEnv ->
                    val cs = args.map { a -> infer(a, argEnv).let { t -> classOfStatic(t).takeIf { prune(t) !is TRec } } }
                    if (ks.none { k -> cs.indices.all { i -> cs[i] == null || JavaArgs.accepts(k.parameterTypes[i], cs[i]!!, JavaArgs.levels.last()) } })
                        err(p.type, "${c.simpleName} に合うコンストラクタがありません（引数: ${args.joinToString(", ") { showTy(nodeTypes[it]!!) }}）")
                    if (cs.none { it == null }) def.javaCtor = pick(ks, cs.filterNotNull())
                }
                def.javaParent = c
            }
            tv is TBroken -> known()
            tv is TDyn -> err(p.type, "<- の親は、前に let で定義した型でなければなりません")
            else -> err(p.type, "<- の後には、レコード型か Java のクラスが必要です: ${showTy(tv)}")
        }
    }

    // ---------- trait ----------

    /** [impl<T> x@Int, …]: フィールド x で、trait T のメンバー x を実装する */
    private fun fieldImpls(def: TRecordDef, n: NodeRecordType, env: TEnv) {
        if (n.impls.isEmpty()) return
        val selfTy = TRec(def, def.params.map { TDyn })
        for ((i, impl) in n.impls.withIndex()) {
            val (node, name) = impl
            val tv = prune(infer(node, env))
            if (tv is TBroken) known()
            val t = traitOf(tv) ?: err(node, "impl<…> には trait が必要です: ${showTy(tv)}")
            val b = t.ns.members[name]?.takeIf { name in t.abstracts || name in t.defaults } ?: err(node, "${t.name} に $name はありません")
            // let x@Int はフィールドの型そのもの、let x@Self -> Int は戻り値の型に合わせる
            val declared = substSelf(open(b.scheme, t.params, traitArgs(def, t, n.implArgs.getOrElse(i) { emptyList() }, env, node)), t, selfTy)
            val wanted = when {
                t.isProperty(name) -> declared
                b.selfChain == 1 -> (prune(declared) as? TFun)?.r ?: TDyn
                else -> err(node, "${t.name} の $name は引数を取るので、フィールドでは実装できません")
            }
            val actual = def.fields.first { it.first == name }.second
            if (!unify(actual, wanted)) err(node, "$name: 型が合いません（${t.name} の型: ${showTy(wanted)}、フィールドの型: ${showTy(actual)}）")
            def.fieldImpls += t to name
            if (t !in def.traits) def.traits += t
        }
        // 既定の実装を、本体と、型の値への $ から見えるようにする
        val inBody = (n.body as? NodeBlock)?.children.orEmpty().filterIsInstance<NodeImpl>()
            .flatMap { it.body.children }.filterIsInstance<NodeVarDecl>().filter { it.impl }.map { it.name }.toSet()
        for (t in def.fieldImpls.map { it.first }.distinct()) if (t !== seqTrait) for (d in t.defaults) {
            if (d in inBody || d in def.fieldsFor(t) || def.findMember(d) != null) continue
            val b = t.ns.members[d] ?: continue
            def.ns.members[d] = Binding(b.scheme, false, b.selfChain)
        }
    }

    /** フィールドの impl だけで実装した trait に、足りないメンバーがないか */
    private fun checkFieldTraits(def: TRecordDef) {
        for (t in def.fieldImpls.map { it.first }.distinct()) {
            if (t in def.blockTraits) continue
            for (a in t.abstracts.keys) if (a !in def.fieldsFor(t) && def.parent?.findMember(a) == null && !def.unsure()) soft { err(def.node, "${t.name} の $a が実装されていません") }
        }
    }

    /** self を最後に受け取るメンバーの型なら、self までの引数の数（obj$m 用）*/
    private fun selfChainOfTy(t: Ty): Int {
        var cur = prune(t)
        var k = 0
        while (cur is TFun) {
            k++
            if (prune(cur.p).let { it is TTrait && it.isSelf }) return k
            cur = prune(cur.r)
        }
        return 0
    }

    /** 型 rec が trait t を実装するときの型引数（@Box<Int>、impl<Box<Int>>）。省略すると Dyn */
    private fun traitArgs(rec: TRecordDef, t: TTraitDef, args: List<TypeExpr>, env: TEnv, n: INode): List<Ty> {
        val old = rec.traitArgs[t]
        if (args.isEmpty()) return t.params.map { TDyn }.also { if (old == null) rec.traitArgs[t] = it }
        if (t.params.isEmpty()) err(n, "${t.name} に型引数は付けられません")
        if (args.size != t.params.size) err(n, "${t.name} の型引数は ${t.params.size} 個です")
        val envT = TEnv(env, typeParams = env.typeParams + rec.params.associateBy { it.name }) // @Box<A!> の A はレコードの型引数
        val ts = args.map { resolveType(it, envT) }
        if (old != null && !ts.indices.all { unify(old[it], ts[it]) })
            err(n, "${rec.name} は、${t.name} を違う型引数で2回実装しています（${showTy(TTrait(t, old))} と ${showTy(TTrait(t, ts))}）")
        rec.traitArgs[t] = ts
        return ts
    }

    /** trait の本体を検査する環境: T! は trait の型引数を指す */
    private fun traitEnv(def: TTraitDef, env: TEnv) = TEnv(env,
        typeParams = env.typeParams + def.params.associateBy { it.name },
        ownerParams = env.ownerParams + def.params.map { it.name })

    /** 本体の検査が済んだメンバーの型を、trait や型の型引数について一般化する（使うたびに型引数を決める）*/
    private fun generalize(def: TTraitDef) = generalize(def.ns, def.params)

    private fun generalize(ns: NsInfo, params: List<TParam>) {
        if (params.isEmpty()) return
        for (e in ns.members.entries) {
            val b = e.value
            for (c in b.cands) if (c.decl.operator == null) c.scheme?.let { s -> if (params[0] !in s.params) c.scheme = Scheme(params + s.params, s.ty) }
            if (e.key == "Self" || params[0] in b.scheme.params) continue
            e.setValue(Binding(Scheme(params + b.scheme.params, b.scheme.ty), b.mutable, b.selfChain, b.decl, b.forward, b.overload, b.cands))
        }
    }

    private fun traitType(n: NodeTrait, env: TEnv): Ty {
        val def = TTraitDef(declName ?: "<trait>")
        def.node = n
        traitDefs[n] = def
        for (p in n.typeParams) def.params += param(p)
        def.ns.members["Self"] = Binding(Scheme(emptyList(), TTypeValue(TypeEntity.Trait(def, def.params))), false)
        val envT = traitEnv(def, env)
        // メンバーの型から、この trait 自身を参照できる（let next@Self -> Box<T!>）
        declName?.let { envT.vars[it.removePrefix(env.prefix)] = Binding(Scheme(emptyList(), TTypeValue(TypeEntity.Trait(def))), false) }
        val nsEnv = TEnv(envT, vars = def.ns.members, prefix = def.name + ".")
        for ((name, te) in n.abstracts) {
            val t = paramTy(te, nsEnv)
            def.abstracts[name] = t
            def.ns.members[name] = Binding(Scheme(def.params, t), false, selfChainOfTy(t))
        }
        def.defaults += n.defaultNames
        (n.body as? NodeBlock)?.children?.filterIsInstance<NodeVarDecl>()?.forEach { def.defaultDecls[it.name] = it }
        val prev = declName
        try { checkNsBody(def.ns, n.body, envT, null, TTrait(def, def.params, isSelf = true)) } finally { declName = prev }
        generalize(def)
        return TTypeValue(TypeEntity.Trait(def))
    }

    // ---------- enum と match ----------

    private fun enumType(n: NodeEnum, env: TEnv): Ty {
        val def = TEnumDef(declName ?: "<enum>")
        def.node = n
        enumDefs[n] = def
        // 型引数: let Maybe<T!> の T と、フィールドの型に出てくる A!
        val names = LinkedHashSet<String>(n.typeParams)
        for ((_, v) in n.variants) for ((_, tn) in v.fields) if (tn is NodeTypeExpr) names += tn.type.typeParamNames()
        for (nm in names) def.params += param(nm)
        val fieldEnv = TEnv(env, typeParams = env.typeParams + def.params.associateBy { it.name }, ownerParams = env.ownerParams + names)
        // フィールドの型から、この enum 自身を参照できる（let List<A!>: enum { Cons[head@A!, tail@List<A!>] … }）
        declName?.let { fieldEnv.vars[it.removePrefix(env.prefix)] = Binding(Scheme(emptyList(), TTypeValue(TypeEntity.Enum(def))), false) }
        val base = n.base?.let { enumBase(n, it, def, fieldEnv) }
        for ((vname, v) in n.variants) {
            val rd = TRecordDef(def.name + "." + vname)
            rd.parent = base
            rd.parentArgs = def.params
            rd.node = v
            rd.enumOf = def
            rd.variantName = vname
            rd.params += def.params
            recordDefs[v] = rd
            for ((fname, tn) in v.fields) rd.fields += fname to fieldType(tn, fieldEnv)
            rd.ownCount = rd.fields.size
            def.variants[vname] = rd
            def.ns.members[vname] = if (v.fields.isEmpty())
                Binding(Scheme(def.params, TRec(rd, def.params)), false) // ただ1つの値
            else
                Binding(Scheme(emptyList(), TTypeValue(TypeEntity.Record(rd))), false) // 構築子
            if (!soft { fieldImpls(rd, v, env) }) rd.incomplete = true
            if (v.body != null || base != null) pendingBodies += Triple(rd, v.body, env) else checkFieldTraits(rd)
        }
        return TTypeValue(TypeEntity.Enum(def))
    }

    /** enum の本体の let と @Trait { … } を持つ型。すべてのバリアントの親になる */
    private fun enumBase(n: NodeEnum, node: NodeRecordType, def: TEnumDef, env: TEnv): TRecordDef {
        val base = TRecordDef(def.name)
        base.node = node
        base.baseOf = def
        base.params += def.params
        recordDefs[node] = base
        def.base = base
        base.ns.members["Self"] = Binding(Scheme(emptyList(), TTypeValue(TypeEntity.Enum(def, def.params))), false)
        val nsEnv = TEnv(env, vars = base.ns.members, prefix = def.name + ".")
        for (a in n.abstracts) {
            soft { declare(nsEnv, a.name, Binding(Scheme(def.params, paramTy(a.type, nsEnv)), false, selfChainOfType(a.type)), a) }
            base.abstracts += a.name
            if (isTraitProperty(a.type)) base.properties += a.name
        }
        pendingBodies += Triple(base, node.body, env)
        return base
    }

    /** 値として使う match を、期待する関数の型で検査する（引数の型をパターンの検査に使う）*/
    private fun checkMatchFn(n: NodeMatch, expected: Ty, env: TEnv) {
        val e = prune(expected).let { if (it !is TTrait) prune(boxInner(it) ?: it) else it }
        if (e is TFun) {
            if (isResult(e.r)) guarded += n.lambda
            results[n.lambda.block.children.single()] = e.r
            val r = matchType(n, e.p, env)
            assign(r, e.r, n, "match の値")
            nodeTypes[n] = e
        } else {
            val s = fresh()
            expect(TFun(s, matchType(n, s, env)), e, n)
        }
    }

    /** v ~ match { … } の値の型（s は v の型）*/
    private fun matchType(n: NodeMatch, s: Ty, env: TEnv): Ty {
        var result: Ty? = null
        var patternsOk = true
        for ((p, body, guard) in n.arms) {
            var armEnv = TEnv(env)
            if (!soft { checkPattern(p, s, armEnv, n, inLet = false) }) {
                patternsOk = false
                for (name in p.names()) armEnv.vars[name] = brokenBinding()
            }
            if (guard != null) {
                expect(infer(guard, armEnv), BOOL, guard, "match の条件")
                armEnv = narrowed(guard, armEnv)
            }
            val t = infer(body, armEnv)
            result = result?.let { join(it, t) } ?: t
        }
        // enum なら、すべてのバリアントを書くか _ が必要（条件の付いた枝は、合わないことがあるので数えない）
        val e = enumView(s)
        if (e != null && patternsOk && n.arms.none { it.irrefutable }) {
            val rows = n.arms.filter { it.guard == null }.map { listOf(it.pattern) }
            val named = rows.mapNotNull { (it[0] as? Pattern.Variant)?.name }.toSet()
            val missing = e.def.variants.keys.mapNotNull { v ->
                if (v !in named) v else uncovered(rows, listOf(e), v)?.first()
            }
            if (missing.isNotEmpty()) soft { err(n, "match が ${e.def.name} を網羅していません（足りない: ${missing.joinToString()}）") }
        }
        val variants = n.arms.map { it.pattern }.filterIsInstance<Pattern.Variant>()
        if (e != null || n.arms.any { it.irrefutable } || variants.isEmpty() || variants.any { it.byType }) matchChecked += n
        return result ?: UNIT
    }

    /**
     * 型 tys の値の並びのうち、rows のどの行にも合わないものの例（すべて合えば null）。only は、先頭の enum を 1 つのバリアントに限る
     *   値を場合に分けるのは、enum、レコード、Seq（要素の数）、Bool。そのほか（数、文字列、Dict、行列など）は、_ か名前がなければ漏れとみなす
     */
    private fun uncovered(rows: List<List<Pattern>>, tys: List<Ty>, only: String? = null): List<String>? {
        if (tys.isEmpty()) return if (rows.isEmpty()) emptyList() else null
        val t = prune(tys[0])
        val rest = tys.drop(1)
        if (t is TBroken) return null // 型の分からないところは、漏れとみなさない
        /** 先頭を、中身 types を持つ 1 つの場合に限ったもの。open は、先頭のパターンの中身（この場合に合わなければ null）*/
        fun case(types: List<Ty>, show: (List<String>) -> String, open: (Pattern) -> List<Pattern>?): List<String>? {
            val rs = rows.mapNotNull { r ->
                (if (r[0].irrefutable) types.map { Pattern.Wild } else open(r[0]))?.let { it + r.drop(1) }
            }
            return uncovered(rs, types + rest)?.let { listOf(show(it.take(types.size))) + it.drop(types.size) }
        }
        fun ofRecord(r: TRec, name: String, isCase: (Pattern.Variant) -> Boolean) = case(
            r.def.fields.indices.map { fieldTy(r, it) },
            { xs -> if (xs.all { it == "_" }) name else name + xs.joinToString(", ", "[", "]") },
        ) { p ->
            (p as? Pattern.Variant)?.takeIf(isCase)?.let { v ->
                val d = patternVariants[v]!!
                r.def.fields.map { (f, _) ->
                    val at = v.fields?.indexOf(f) ?: d.fields.take(d.ownCount).indexOfFirst { it.first == f }
                    v.subs?.getOrNull(at) ?: Pattern.Wild
                }
            }
        }
        val heads = rows.map { it[0] }
        if (only == null && heads.all { it.irrefutable }) return case(emptyList(), { "_" }) { null } // 分けなくてよい（再帰する enum で終わるように）
        val ev = enumView(t)
        if (ev != null) return ev.def.variants.entries.filter { only == null || it.key == only }
            .firstNotNullOfOrNull { (name, d) -> ofRecord(TRec(d, ev.args), name) { it.name == name } }
        if (t is TRec && heads.any { it is Pattern.Variant }) return ofRecord(t, t.def.name) { p -> patternVariants[p]?.let { t.def.isA(it) } == true }
        if (seqElem(t) != null && heads.any { it is Pattern.Seq }) {
            val el = seqElem(t)!!
            val most = heads.maxOf { (it as? Pattern.Seq)?.subs?.size ?: 0 }
            return (0..most + 1).firstNotNullOfOrNull { n ->
                case(List(n) { el }, { xs -> (if (n > most) xs + "…" else xs).joinToString(", ", "#(", ")") }) { p ->
                    (p as? Pattern.Seq)?.let { q ->
                        val k = q.subs.size
                        if (q.rest < 0) q.subs.takeIf { k == n }
                        else if (k > n) null else q.subs.take(q.rest) + List(n - k) { Pattern.Wild } + q.subs.drop(q.rest)
                    }
                }
            }
        }
        if (isCon(t, "Bool") || t === BOOL) return listOf(true, false).firstNotNullOfOrNull { b ->
            case(emptyList(), { "$b" }) { p -> emptyList<Pattern>().takeIf { (p as? Pattern.Lit)?.value == b } }
        }
        return case(emptyList(), { "_" }) { null }
    }

    /** パターン p を型 t の値に当てるときの検査。受け取る名前を env に宣言する */
    private fun checkPattern(p: Pattern, t: Ty, env: TEnv, at: INode, inLet: Boolean) {
        when (p) {
            Pattern.Wild -> {}
            is Pattern.Bind -> declare(env, p.name, Binding(Scheme(emptyList(), t), false), at)
            is Pattern.Lit -> {
                val lt = when (p.value) {
                    is Int -> INT
                    is Double -> DOUBLE
                    is String -> STRING
                    is Boolean -> BOOL
                    is Long -> LONG
                    is Float -> FLOAT
                    else -> UNIT
                }
                if (enumView(t) != null) err(at, "パターン $p: ${showTy(t)} の値には合いません")
                if (!unify(lt, t) && !(isNum(lt) && isNum(t))) err(at, "パターン $p: 型が合いません（値: ${showTy(t)}）")
            }
            is Pattern.Matrix -> {
                val def = ((root.find(Matrices.TYPE) ?: env.find(Matrices.TYPE))?.let { prune(infer(p.type, env)) as? TTypeValue }?.of as? TypeEntity.Record)?.def
                    ?.takeIf { d -> d.fields.map { it.first } == listOf("rows", "cols", "values") } ?: err(p.type, Matrices.HINT)
                val x = prune(t)
                if (x is TMeta) x.ref = TRec(def, emptyList())
                else if (x !is TDyn && !(x is TRec && x.def.isA(def))) err(at, "パターン $p: ${showTy(x)} は行列ではありません")
                for (sp in p.subs) checkPattern(sp, if (p.size) INT else DOUBLE, env, at, inLet)
            }
            is Pattern.Seq -> {
                val x = prune(t)
                if (x is TMeta) x.ref = seq(fresh())
                val el = if (x is TDyn) TDyn else seqElem(x) ?: err(at, "パターン $p: ${showTy(x)} は Seq ではありません")
                p.subs.forEachIndexed { i, sp ->
                    if (i == p.rest) declare(env, p.restName!!, Binding(Scheme(emptyList(), if (x is TDyn) TDyn else seq(el)), false), at)
                    checkPattern(sp, el, env, at, inLet)
                }
                if (p.rest == p.subs.size) declare(env, p.restName!!, Binding(Scheme(emptyList(), if (x is TDyn) TDyn else seq(el)), false), at)
            }
            is Pattern.Dict -> {
                val def = ((prune(infer(p.type, env)) as? TTypeValue)?.of as? TypeEntity.Record)?.def ?: err(p.type, "Dict がありません")
                val x = prune(t)
                if (x is TMeta) x.ref = freshRec(def)
                val r = prune(x)
                if (r !is TDyn && !(r is TRec && r.def.isA(def))) err(at, "パターン $p: ${showTy(r)} は Dict ではありません")
                val (key, value) = if (r is TRec) upcast(r, def).args else listOf(TDyn, TDyn)
                for (k in p.keys) checkPattern(Pattern.Lit(k), key, env, at, inLet)
                for (sp in p.subs) checkPattern(sp, value, env, at, inLet)
            }
            is Pattern.Variant -> {
                val x = prune(t)
                if (recordPattern(p, x, env, at, inLet)) return
                // どの enum のパターンか
                val def: TEnumDef = p.prefix?.let { pre ->
                    val tv = prune(infer(pre, env))
                    ((tv as? TTypeValue)?.of as? TypeEntity.Enum)?.def ?: if (tv is TBroken) known() else err(pre, "enum ではありません: ${showTy(tv)}")
                } ?: enumView(x)?.def ?: run {
                    if (x is TDyn) {
                        // 分からない: フィールドは Dyn として受け取る
                        p.subs?.forEach { checkPattern(it, TDyn, env, at, inLet) }
                        return
                    }
                    if (x !is TMeta) err(at, "パターン $p: ${p.name} は enum のバリアントでもレコード型でもありません（値: ${showTy(x)}）")
                    err(at, "パターン $p: ${showTy(x)} は enum ではありません（Enum.${p.name} のように enum の名前を書いてください）")
                }
                val rd = def.variants[p.name] ?: err(at, "${def.name} に ${p.name} はありません" + renamed(def, p.name))
                patternVariants[p] = rd
                val args: List<Ty> = when {
                    x is TDyn -> def.params.map { TDyn }
                    x is TMeta -> def.params.map { fresh() as Ty }.also { x.ref = TEnum(def, it) }
                    else -> {
                        val ev = enumView(x)
                        if (ev == null || ev.def !== def) err(at, "パターン $p: ${showTy(x)} の値には合いません")
                        if (inLet && x is TRec && x.def !== rd) err(at, "パターン $p: ${showTy(x)} の値には合いません")
                        ev.args
                    }
                }
                checkFields(p, TRec(rd, args), env, at, inLet)
            }
        }
    }

    /** バリアントやレコードのパターン p の [ ] の中 */
    private fun checkFields(p: Pattern.Variant, r: TRec, env: TEnv, at: INode, inLet: Boolean) {
        val subs = p.subs ?: return
        val d = r.def
        if (p.fields == null && subs.size != d.ownCount) err(at, "${d.name} のフィールドは ${d.ownCount} 個ですが、パターンは ${subs.size} 個です")
        subs.forEachIndexed { i, sp ->
            val k = p.fields?.get(i)?.let { f -> d.fields.indexOfFirst { it.first == f }.also { if (it < 0) err(at, "${d.name} に $f というフィールドはありません") } } ?: i
            checkPattern(sp, fieldTy(r, k), env, at, inLet)
        }
    }

    /** p がレコード型のパターンなら、検査して true。enum のバリアントなら false */
    private fun recordPattern(p: Pattern.Variant, x: Ty, env: TEnv, at: INode, inLet: Boolean): Boolean {
        if (p.prefix == null) {
            if (enumView(x)?.def?.let { it.variants.containsKey(p.name) || x !is TDyn } == true) return false
            if (env.find(p.name) == null) return false
        } else if ((prune(infer(p.prefix, env)) as? TTypeValue)?.of is TypeEntity.Enum) return false
        val tv = prune(infer(p.type, env))
        if (tv is TBroken) known()
        val def = ((tv as? TTypeValue)?.of as? TypeEntity.Record)?.def?.takeIf { it.enumOf == null && it.baseOf == null }
            ?: if (p.prefix == null && x is TDyn) return false else err(at, "パターン $p: ${p.name} は enum のバリアントでもレコード型でもありません")
        p.byType = true
        if (x is TDyn) { // enum のバリアントかもしれないので、実行時に決める
            p.subs?.forEach { checkPattern(it, TDyn, env, at, inLet) }
            return true
        }
        val e = TypeEntity.Record(def)
        val r = when {
            x is TMeta -> freshRec(def).also { x.ref = it }
            x is TRec && x.def.isA(def) -> upcast(x, def)
            else -> narrowTo(x, e) as? TRec ?: err(at, "パターン $p: ${showTy(x)} の値には合いません")
        }
        patternVariants[p] = def
        checkFields(p, r, env, at, inLet)
        return true
    }

    /** Self を t に置き換えた型 */
    private fun substSelf(t: Ty, from: TTraitDef, to: Ty): Ty = when (val x = prune(t)) {
        is TTrait -> if (x.def === from && x.isSelf) to else TTrait(x.def, x.args.map { substSelf(it, from, to) }, x.isSelf)
        is TFun -> TFun(substSelf(x.p, from, to), substSelf(x.r, from, to), x.inline)
        is TCon -> TCon(x.name, x.args.map { substSelf(it, from, to) })
        is TRec -> TRec(x.def, x.args.map { substSelf(it, from, to) })
        is TEnum -> TEnum(x.def, x.args.map { substSelf(it, from, to) })
        else -> x
    }

    /** 型の本体の中の @Trait { impl let … } */
    private fun implBlock(n: NodeImpl, env: TEnv): Ty {
        val tv = prune(infer(n.trait, env))
        if ((tv as? TTypeValue)?.of is TypeEntity.Java) { // Java の interface（メソッドは prepareInherit で決めた）
            val rec = currentSelf?.takeIf { env.vars === it.ns.members } ?: err(n, "@${showTy(tv).removePrefix("型 ")} { … } は型の本体の中でのみ使えます")
            for (c in n.body.children) if (c is NodeVarDecl && c.impl) overrideDecl(c, rec, env) else infer(c, env)
            return UNIT
        }
        if (tv is TBroken) known()
        val def = traitOf(tv) ?: err(n.trait, "@ の後には trait が必要です: ${showTy(tv)}")
        val rec = (env.find("Self")?.let { prune(instantiate(it.scheme)) } as? TTypeValue)?.of
            .let { s -> (s as? TypeEntity.Enum)?.def?.base?.let { TypeEntity.Record(it) } ?: s as? TypeEntity.Record }
            ?: err(n, "@${def.name} { … } は型の本体の中でのみ使えます")
        rec.def.parent?.ancestors()?.firstOrNull { def in it.traits }?.let {
            err(n, "${it.name} がすでに ${def.name} を実装しているので、@${def.name} を付けずに、本体に impl let を直接書いてください")
        }
        val selfRec = TRec(rec.def, rec.def.params.map { TDyn })
        val selfTy = rec.def.valueTy(selfRec.args)
        val members = def.abstracts.keys + def.defaults
        val byField = rec.def.fieldsFor(def)
        rec.def.blockTraits += def
        val args = traitArgs(rec.def, def, n.args, env, n.trait)
        // 既定の実装（この本体で impl しないもの）を先に見えるようにする。impl の本体から self$opt のように呼べるように
        val written = n.body.children.filterIsInstance<NodeVarDecl>()
        val implemented = written.filter { it.impl }.map { it.name }.toSet()
        if (def !== seqTrait) for (d in def.defaults) { // Seq の既定の実装は $ で引いたときに探す
            if (d in implemented || d in byField || env.vars[d] != null || rec.def.parent?.findMember(d) != null) continue
            val b = def.ns.members[d] ?: continue
            env.vars[d] = Binding(b.scheme, false, b.selfChain) // 既定の実装（実行時に写される。名前で引く）
        }
        if (def !in rec.def.traits) rec.def.traits += def
        // enum の本体: 書かなかったメンバーは、バリアントが impl let で実装する
        if (rec.def.baseOf != null) for (a in def.abstracts.keys) if (a !in implemented && env.vars[a] == null) {
            val t = substSelf(open(def.ns.members[a]!!.scheme, def.params, args), def, rec.def.valueTy(rec.def.params))
            val te = def.node?.abstracts?.firstOrNull { it.first == a }?.second
            env.vars[a] = Binding(Scheme(rec.def.params, t), false, te?.let { selfChainOfType(it) } ?: def.ns.members[a]!!.selfChain)
            rec.def.abstracts += a
            if (def.isProperty(a)) rec.def.properties += a
        }
        for (c in n.body.children) if (!soft {
            if (c is NodeVarDecl) {
                if (c.impl && c.name !in members) err(c, "${def.name} に ${c.name} はありません")
                if (c.impl && c.name in byField) err(c, "${def.name} の ${c.name} は、フィールドで実装済みです")
                if (!c.impl && c.name in members) err(c, "${c.name} は ${def.name} のメンバーなので impl を付けてください")
            }
            val declared = (c as? NodeVarDecl)?.takeIf { it.impl && it.typeAnn == null && it.typeArgs.isEmpty() }
                ?.let { d -> def.ns.members[d.name]?.let { d to open(it.scheme, def.params, args) } }
            if (declared != null) {
                // trait の型（Self をこの型にしたもの）を文脈にして検査する
                val (d, t) = declared
                d.matchAsFunction()
                val expected = substSelf(t, def, selfTy)
                checkAssign(d.init, expected, env, d.name)
                // 外から見た型は、レコードの型引数について一般化する（Cell<Int> の $get が Int になるように）
                val outer = substSelf(t, def, rec.def.valueTy(rec.def.params))
                declare(env, d.name, Binding(Scheme(rec.def.params, outer), false, selfChainOfInit(d.init), d), d)
                rec.def.implDecls[d.name] = d
                nodeTypes[d] = expected
            } else {
                infer(c, env)
                if (c is NodeVarDecl && c.impl) {
                    rec.def.implDecls[c.name] = c
                    if (c.typeAnn != null && c.typeArgs.isEmpty()) checkImplType(c, def, args, rec.def, env)
                }
            }
            if (c is NodeVarDecl && c.impl) rec.def.parent?.findMember(c.name)?.let { (o, b) -> // 親のメンバーの上書きにもなる
                b.decl?.let { overridden += it }
                val want = subst(b.scheme.ty, o.params.zip(upcast(selfRec, o).args).toMap())
                if (b.selfChain != selfChainOfInit(c.init) || !conforms(instantiate(env.vars[c.name]!!.scheme), if (b.selfChain >= 1) withSelf(want, b.selfChain, selfTy) else want, c))
                    err(c, "${c.name}: ${o.name} の ${c.name} と型が合いません")
            }
        }) patch(c, env)
        for (a in def.abstracts.keys) if (a !in byField && env.vars[a] == null && !rec.def.unsure() && written.none { it.name == a } && rec.def.parent?.findMember(a) == null) err(n, "${def.name} の $a が実装されていません")
        return UNIT
    }

    /**
     * 本体の @Trait { … } を先に見て、型が trait を実装することを記録する。
     * ブロックより前に書いたメンバーの中でも、self を trait の値として使えるように。間違いは implBlock が知らせる
     */
    private fun announceTraits(def: TRecordDef, body: INode, env: TEnv) {
        for (n in (body as? NodeBlock)?.children.orEmpty()) if (n is NodeImpl) probe {
            traitOf(prune(infer(n.trait, env)))?.takeIf { t -> def.parent?.ancestors()?.any { t in it.traits } != true }?.let { t ->
                traitArgs(def, t, n.args, env, n.trait)
                if (t !in def.traits) def.traits += t
            }
        }
    }

    /** 型を書いた impl let（impl let get@Self -> Int: …）の型が、trait のメンバーの型に合うか */
    private fun checkImplType(d: NodeVarDecl, def: TTraitDef, args: List<Ty>, rec: TRecordDef, env: TEnv) {
        val s = def.ns.members[d.name]?.scheme ?: return
        val t = subst(s.ty, def.params.zip(args).toMap()) // メンバー自身の型引数は、決まった型では実装できないので残す
        val actual = instantiate((env.vars[d.name] ?: return).scheme)
        val shown = showTy(substSelf(t, def, TCon("Self"))) to d.typeAnn.toString()
        if (!conforms(actual, substSelf(t, def, rec.valueTy(rec.params.map { TDyn })), d))
            err(d, "${d.name}: 型が合いません（${def.name} の型: ${shown.first}、impl の型: ${shown.second}）")
    }

    /**
     * 型 a の値を、型 w の値としてそのまま使えるか（変換や Maybe への箱詰めはしない）。
     * 関数の引数は逆向き、戻り値は同じ向きに調べる（Shape を返すメンバーを、Circle を返す関数で実装できる）
     */
    private fun conforms(a0: Ty, w0: Ty, n: INode): Boolean {
        val a = prune(a0)
        val w = prune(w0)
        if (a is TFun && w is TFun) return (a.inline || !w.inline) && conforms(w.p, a.p, n) && conforms(a.r, w.r, n)
        if (needsBox(a, w)) return false
        return probe { assign(a, w, n) } != null
    }

    private fun namespace(n: NodeNamespace, env: TEnv): Ty {
        val existing = env.vars[n.name] ?: if (n.name in NodeNamespace.BUILTIN) root.vars[n.name] else null
        val (ns, self) = when (val t = existing?.let { prune(instantiate(it.scheme)) }) {
            is TBroken -> known()
            null -> {
                val ns = NsInfo(env.prefix + n.name)
                env.vars[n.name] = Binding(Scheme(emptyList(), TNs(ns)), false)
                ns to null
            }
            is TNs -> t.ns to null
            is TTypeValue -> {
                (t.of as? TypeEntity.Trait)?.let { e -> // 型引数のある trait への追加: T! は trait の型引数
                    checkNsBody(e.def.ns, n.body, traitEnv(e.def, env), null, TTrait(e.def, e.def.params, isSelf = true))
                    generalize(e.def)
                    return TNs(e.def.ns)
                }
                // 型引数のある型への追加も同じ
                val (params, me) = when (val e = t.of) {
                    is TypeEntity.Record -> e.def.params to TypeEntity.Record(e.def, e.def.params)
                    is TypeEntity.Enum -> e.def.params to TypeEntity.Enum(e.def, e.def.params)
                    else -> emptyList<TParam>() to t.of
                }
                val ns = nsOfValue(t)!!
                if (params.isNotEmpty()) {
                    val envT = TEnv(env, typeParams = params.associateBy { it.name }, ownerParams = params.map { it.name }.toSet())
                    checkNsBody(ns, n.body, envT, TTypeValue(me))
                    generalize(ns, params)
                    return TNs(ns)
                }
                ns to t
            }
            else -> err(n, "namespace ${n.name}: 同じ名前の変数が既にあります")
        }
        // 型の本体の中の namespace: T! は、外側の型のものではなく、その let のもの
        checkNsBody(ns, n.body, TEnv(env, typeParams = emptyMap(), ownerParams = emptySet()), self)
        return TNs(ns)
    }

    // ---------- ユーザーのノード用の道具（rules から使う）----------

    /** #(a, b, c) の型: 要素の型をそろえた Seq */
    fun seqLiteral(items: List<INode>, env: TEnv): Ty {
        val e: Ty = fresh()
        for (it in items) expect(infer(it, env), e, it, "Seq の要素")
        return seq(e)
    }

    /** xs#i の型 */
    fun index(target: INode, idx: INode, env: TEnv): Ty {
        val t = prune(infer(target, env))
        expect(infer(idx, env), INT, idx, "添字")
        if (t is TDyn) return TDyn
        val e = fresh()
        expect(t, seq(e), target, "# の左辺")
        return e
    }

    // ---------- Java の型 ----------

    private fun boxedOf(c: Class<*>): Class<*> = if (c.isPrimitive) c.kotlin.javaObjectType else c

    // ---------- Java の呼び出しの静的な解決 ----------
    //
    // 実行時の CakeNativeMethod と同じ規則（JavaArgs）で、引数の数と静的な型から1つに決まるものを解決する。
    // 引数の静的な型が分からない（Dyn など）ときは、実行時に選ぶ。

    /** 値の静的な型に対応する Java のクラス（分からなければ null） */
    private fun classOfStatic(t: Ty): Class<*>? = when (val x = prune(t)) {
        is TCon -> when (x.name) {
            "Seq" -> ISeq::class.java
            "Unit" -> Unit::class.java
            else -> BUILTIN_CLASS[x.name]
        }
        is TJava -> x.clazz
        is TFun -> CakeFunction::class.java
        is TRec -> if (x.def.javaSupers().isEmpty()) CakeRecord::class.java else null // 実行時のクラスで選ぶ
        else -> null
    }

    /** $ のレシーバの Java のクラス（namespace のメンバーやフィールドは呼び出し側で先に見る）*/
    private fun javaReceiverClass(t: Ty, name: String): Class<*>? = when (val x = prune(t)) {
        is TJava -> x.clazz
        is TRec, is TEnum -> recView(x)?.def?.javaSupers()?.firstOrNull { c -> c.methods.any { it.name == name && !Modifier.isStatic(it.modifiers) } }
        is TCon -> if (x.name == "Seq") null else classOfStatic(x)
        else -> null
    }

    private fun sameParams(m: Executable, ps: List<Ty>): Boolean =
        m.parameterCount == ps.size && ps.indices.all { boxedOf(m.parameterTypes[it]) == javaClassOfTy(ps[it]) }

    /** 変換のいちばん少ない段階で当てはまるもののうち、最も具体的なもの。1つに決まらなければ null */
    private fun <T : Executable> pick(ms: List<T>, args: List<Class<*>>): T? {
        for (level in JavaArgs.levels) {
            val fit = ms.filter { m -> m.parameterCount == args.size && args.indices.all { JavaArgs.accepts(m.parameterTypes[it], args[it], level) } }
            if (fit.isEmpty()) continue
            return fit.filter { a -> fit.all { b -> a === b || JavaArgs.moreSpecific(a.parameterTypes, b.parameterTypes) } }
                .let { best -> best.singleOrNull() ?: best.firstOrNull { !java.lang.reflect.Modifier.isAbstract(it.modifiers) } }
        }
        return null
    }

    /**
     * target が、同じ名前のメソッドが2つ以上ある Java のメソッドなら、そのクラス
     * （1つだけなら javaRefs で扱う。namespace のメンバーやフィールドは対象外）
     */
    private fun javaMember(target: INode, env: TEnv): Class<*>? {
        val (left, name, targs) = when (target) {
            is NodeDollar -> Triple(target.target ?: return null, target.name, target.typeArgNodes)
            is NodeMember -> Triple(target.target, target.name, target.typeArgNodes)
            else -> return null
        }
        val t = prune(inferTarget(left, env))
        inferred[left] = t // 続けて target を推論するときに使う
        if (targs != null) return null
        val c = if (target is NodeDollar) {
            if (target.viaSuper || nsOfInstance(t)?.members?.containsKey(name) == true || runtimeNsHas(t, name)) return null
            if (t is TRec && (t.def.fields.any { it.first == name } || t.def.findMember(name) != null)) return null
            javaReceiverClass(t, name) ?: return null
        } else {
            val tv = t as? TTypeValue ?: return null
            if (nsOfValue(tv)?.members?.containsKey(name) == true) return null
            val c = when (val e = tv.of) {
                is TypeEntity.Java -> e.clazz
                is TypeEntity.Builtin -> BUILTIN_CLASS[e.name] ?: return null
                else -> return null
            }
            if (!immutableRef(left, env) || runtimeNsHas(javaTy(c), name)) return null
            if (try { Modifier.isStatic(c.getField(name).modifiers) } catch (_: NoSuchFieldException) { false }) return null
            c
        }
        return c.takeIf { it.methods.count { m -> m.name == name && !m.isBridge } > 1 }
    }

    /** Java に渡す引数のクラス（分からなければ null）。{ … } は、渡す先が決まってから checkFns で検査する */
    private fun argClasses(args: List<INode>, env: TEnv): List<Class<*>?> =
        args.map { a -> if (a is NodeFunction) CakeFunction::class.java else classOfStatic(infer(a, env)) }

    /** 引数の { … } を、選んだメソッド m の引数の型に合わせて検査する。m が実行時に決まる（null）なら、型は決めない */
    private fun checkFns(args: List<INode>, m: Executable?, env: TEnv) = args.forEachIndexed { i, a ->
        if (a is NodeFunction && (m == null || !checkSam(a, m.parameterTypes[i], env))) checkFn(a, TFun(TDyn, TDyn), env)
    }

    /** 関数型 interface の c に渡す { … } の検査。c が関数型 interface でなければ false */
    private fun checkSam(f: NodeFunction, c: Class<*>, env: TEnv): Boolean {
        val m = JavaFunctions.method(c) ?: return false
        val ps = m.parameterTypes.map { javaTy(it) }.ifEmpty { listOf(UNIT) }
        if (f.arity > ps.size) err(f, "${JavaFunctions.name(m)} が渡す値は ${m.parameterCount} 個ですが、関数の引数が ${f.arity} 個あります")
        val r = fresh()
        val rest = fresh()
        checkFn(f, fn(*(ps.take(f.arity) + rest).toTypedArray()), env)
        if (f.arity == ps.size) unify(rest, r)
        else if (prune(rest).let { it !is TFun && it !is TDyn && it !is TMeta })
            err(f, "${JavaFunctions.name(m)} は値を ${ps.size} 個渡しますが、関数の引数は ${f.arity} 個です")
        else expect(rest, fn(*(ps.drop(f.arity) + r).toTypedArray()), f)
        val to = m.returnType
        val from = classOfStatic(r)
        if (to != Void.TYPE && from != null && !(from == Unit::class.java && !to.isPrimitive) && !JavaArgs.accepts(to, from, JavaArgs.levels.last))
            err(f, "${JavaFunctions.name(m)} に渡す関数は ${showTy(javaTy(to))} を返す必要があります（実際: ${showTy(r)}）")
        return true
    }

    /** (args…) ~ T.m / (args…) ~ obj$m。引数の数が合うメソッドがなければ null（1つずつ渡す規則にまかせる）*/
    private fun javaCallSite(n: NodeCall, target: INode, c: Class<*>, env: TEnv): Ty? {
        val name = if (target is NodeDollar) target.name else (target as NodeMember).name
        val all = c.methods.filter { it.name == name && !it.isBridge }
        val k = n.args.size
        val statics = all.filter { Modifier.isStatic(it.modifiers) && maxOf(1, it.parameterCount) == k }
        val instances = all.filter { !Modifier.isStatic(it.modifiers) && it.parameterCount == (if (target is NodeDollar) k else k - 1) }
        if (instances.isEmpty() && (target is NodeDollar || statics.isEmpty())) return null

        val classes = argClasses(n.args, env)
        nodeTypes[target] = TDyn
        if (target is NodeDollar) inferred.remove(target.target) else inferred.remove((target as NodeMember).target)
        val known = classes.filterNotNull()
        fun dynamic(): Ty { checkFns(n.args, null, env); return TDyn } // 実行時に選ぶ
        if (known.size < classes.size) return dynamic()
        fun call(m: Method, receiver: INode?, args: List<INode>): Ty {
            if (m.parameterCount > 0) checkFns(args, m, env) else checkFns(args, null, env)
            if (receiver is NodeFunction) checkFns(listOf(receiver), null, env)
            val jc = JavaCall(JavaArgs.accessible(m, c), receiver, args, returnTy(m))
            javaCalls[n] = jc
            return jc.resultType
        }
        if (target is NodeDollar) return pick(instances, known)?.let { call(it, target.target, n.args) } ?: dynamic()
        // 引数なしの static は unit を1つ渡して呼ぶ
        if (k == 1 && known[0] == Unit::class.java) statics.firstOrNull { it.parameterCount == 0 }?.let { return call(it, null, n.args) }
        pick(statics, known)?.let { return call(it, null, n.args) }
        if (c.isAssignableFrom(known.last())) pick(instances, known.dropLast(1))?.let { return call(it, n.args.last(), n.args.dropLast(1)) }
        return dynamic()
    }

    /** コンストラクタ: let で束縛した `クラス`<型> か、その場の `クラス`<型> */
    private fun constructorCall(target: INode, args: List<INode>, env: TEnv): JavaCall? {
        if (target !is NodeVar && target !is NodeClassRef) return null
        if (!immutableRef(target, env)) return null
        val tv = prune(nodeTypes[target] ?: return null) as? TTypeValue ?: return null
        val java = tv.of as? TypeEntity.Java ?: return null
        val ps = java.ctorParams ?: return null
        if (args.size != maxOf(1, ps.size) || !Modifier.isPublic(java.clazz.modifiers)) return null
        val ctor = java.clazz.constructors.firstOrNull { sameParams(it, ps) } ?: return null
        return JavaCall(ctor, null, args, javaTy(java.clazz).let { if (JavaArgs.throwing(ctor)) result(it) else it })
    }

    /** (args…) ~ T（<型> なし）: 引数の数と静的な型から、コンストラクタを1つ選ぶ */
    private fun constructorSite(n: NodeCall, target: INode, c: Class<*>, env: TEnv): Ty {
        val all = JavaConstructors.of(c)
        if (JavaFunctions.method(c) != null && n.args.size == 1) { // { … } ~ Runnable
            val a = n.args[0]
            if (a is NodeFunction) checkSam(a, c, env)
            else prune(infer(a, env)).let { t -> classOfStatic(t)?.let { if (!JavaArgs.accepts(c, it, 0)) err(n, "${c.simpleName} にできるのは関数だけです（実際: ${showTy(t)}）") } }
            return javaTy(c)
        }
        if (all.isEmpty()) err(n, "${c.simpleName} は、呼び出して値を作れない型です")
        if (n.target !== target) return applyArgs(infer(n.target, env), n.args, env, n) // (b) ~ ((a) ~ T)
        val classes = argClasses(n.args, env)
        val k = n.args.size
        val more = all.any { it.parameterCount > k } // 続きを待つ関数になるかもしれない
        val known = classes.filterNotNull()
        if (known.size < k) checkFns(n.args, null, env)
        if (known.size < k) return if (more || all.any(JavaArgs::throwing)) TDyn else javaTy(c)
        val ctor = (if (k == 1 && known[0] == Unit::class.java) all.firstOrNull { it.parameterCount == 0 } else null) ?: pick(all, known)
        checkFns(n.args, ctor?.takeIf { it.parameterCount > 0 }, env)
        if (ctor == null) {
            if (more || all.any { it.parameterCount == k }) return TDyn // 実行時に選ぶ
            err(n, "${c.simpleName} に、引数が $k 個のコンストラクタはありません")
        }
        val ty = javaTy(c).let { if (JavaArgs.throwing(ctor)) result(it) else it }
        if (immutableRef(target, env) && Modifier.isPublic(c.modifiers)) javaCalls[n] = JavaCall(ctor, null, n.args, ty)
        return ty
    }

    // ---------- 関数を受け取る Seq の関数 ----------

    /** 渡す関数の引数の型（要素の型から）と、戻り値が Bool か。index は、その関数が何番目の引数か */
    private class Callback(val name: String, val index: Int, val bool: Boolean, val params: (Ty) -> List<Ty>)

    private val callbacks: Map<String, Callback> = buildList {
        for (nm in listOf("map", "flatMap", "each", "sortBy", "sortByDesc")) add(Callback(nm, 0, false) { listOf(it) })
        for (nm in listOf("filter", "count", "any", "all", "find")) add(Callback(nm, 0, true) { listOf(it) })
        add(Callback("mapIndexed", 0, false) { listOf(INT, it) })
        add(Callback("reduce", 0, false) { listOf(TDyn, it) })
        add(Callback("fold", 1, false) { listOf(TDyn, it) })
    }.associateBy { it.name }

    /** target が xs$map か Seq.map のような組み込みの関数なら、(関数の位置, 規則, 要素の型) */
    private fun seqCallback(target: INode, args: List<INode>, env: TEnv): Triple<Int, Callback, Ty>? {
        val (left, name) = when (target) {
            is NodeDollar -> (target.target ?: return null) to target.name
            is NodeMember -> target.target to target.name
            else -> return null
        }
        val cb = callbacks[name] ?: return null
        if (cb.index >= args.size || ownSeqMember(name)) return null
        val t = nodeTypes[left]?.let { prune(it) } ?: return null
        return when {
            target is NodeMember -> if ((t as? TTypeValue)?.of.let { it is TypeEntity.Builtin && it.name == "Seq" }) Triple(cb.index, cb, TDyn) else null
            t is TRec && (t.def.fields.any { it.first == name } || t.def.findMember(name) != null) -> null // 自分で実装した map など
            seqElem(t) != null -> Triple(cb.index, cb, seqElem(t)!!)
            else -> null
        }
    }

    /** 値は、渡した関数の戻り値の型 */
    private fun checkCallback(a: INode, cb: Callback, elem: Ty, env: TEnv, call: NodeCall): Ty {
        val ps = cb.params(elem)
        checkArity(a, ps.size, cb.name, call)
        val what = "${cb.name} に渡す関数"
        val r = if (cb.bool) BOOL else fresh()
        when {
            a is NodeFunction -> checkFn(a, fn(*(ps + r).toTypedArray()), env)
            a is NodeMatch && ps.size == 1 -> checkMatchFn(a, TFun(ps[0], r), env)
            else -> {
                var t = prune(infer(a, env))
                for (i in ps.indices) t = prune((t as? TFun ?: return TDyn).r)
                if (cb.bool && t is TFun) err(a, "${what}は、引数 ${ps.size} 個で Bool を返す必要があります（実際の値: ${showTy(t)}）")
                return if (t is TMeta || t is TParam) TDyn else t // 型引数のある関数の戻り値は、引数で変わる
            }
        }
        return r
    }

    /** その場に書いた { x, y | … } の引数が、渡される値の数より多くないか（多いと、呼ばれずに関数のまま残る）*/
    private fun checkArity(a: INode, given: Int, name: String, call: NodeCall) {
        if (a !is NodeFunction || a.arity <= given) return
        val hint = if (name == "map" && a.arity == 2) "番号も受け取るなら mapIndexed { i, x | … }、" else ""
        err(if (a.pos != null) a else call, "$name が渡す値は $given 個ですが、関数の引数が ${a.arity} 個あります（${hint}関数を返すなら { x | { y | … } } と書いてください）")
    }

    // ---------- レコードのコピー ----------

    /** 静的に型が決まったコピー（コンパイル版は、レコードのクラスを直接 new する）*/
    val copyDefs = IdentityHashMap<NodeCopy, TRecordDef>()

    /** s ~ [x: v, …] の型。フィールドの名前と値の型を検査する。path は、[look$bins: 5] の中なら "look$" */
    private fun copyType(n: NodeCopy, s0: Ty, env: TEnv, path: String = ""): Ty {
        var s = prune(s0)
        val type = n.type?.let { tn ->
            val tv = prune(infer(tn, env))
            if (tv is TDyn) null
            else (tv as? TTypeValue)?.let { entityTy(it.of) } ?: err(tn, "型ではありません: ${showTy(tv)}")
        }
        if (type is TRec) {
            when {
                s is TRec && s.def !== type.def && type.def.isA(s.def) -> s = type // 実行時に調べる
                s is TRec && !s.def.isA(type.def) -> err(n, "${type.def.name} の値が必要です（実際: ${showTy(s)}）")
                s is TRec -> {}
                s is TDyn || s is TTrait || (s is TEnum && type.def.enumOf === s.def) -> s = type // 実行時に調べる
                s is TMeta -> { val f = freshRec(type.def); s.ref = f; s = f }
                else -> err(n, "${type.def.name} の値が必要です（実際: ${showTy(s)}）")
            }
        } else if (type != null) assign(s, type, n)
        for ((name, _) in n.fields) noteUse(n.pos, path + name, s)
        if (s !is TRec) {
            if (s is TCon || s is TJava || s is TFun) err(n, "[フィールド: 値] でコピーできるのはレコードだけです（実際: ${showTy(s)}）")
            n.fields.forEach { infer(it.second, env) }
            if (s is TMeta) s.ref = TDyn
            return if (s is TTrait || s is TEnum) s else TDyn
        }
        // 型引数は、置き換えないフィールドからは元のもの、置き換えるフィールドからは新しい値の型で決まる
        val out = freshRec(s.def)
        val changed = n.fields.map { (name, v) ->
            s.def.fields.indexOfFirst { it.first == name }.also { if (it < 0) err(v, "${s.def.name} に $name はありません") }
        }
        for (i in s.def.fields.indices) if (i !in changed) unify(fieldTy(s, i), fieldTy(out, i))
        n.fields.forEachIndexed { j, (name, v) ->
            val to = fieldTy(out, changed[j])
            if (v is NodeNestedCopy) assign(copyType(v.copy, fieldTy(s, changed[j]), env, "$path$name$").also { nodeTypes[v] = it }, to, v, name, Conv.WIDEN)
            else checkAssign(v, to, env, name, Conv.WIDEN)
        }
        out.args.forEachIndexed { i, a -> if (prune(a) is TMeta) unify(a, s.args[i]) }
        // 継承した型とその親は、実行時の型のままコピーする
        if (!s.def.inherits && !mayHaveSub(s.def)) copyDefs[n] = s.def
        return out
    }

    private fun immutableRef(n: INode, env: TEnv): Boolean = when (n) {
        is NodeVar -> env.find(n.name)?.mutable == false
        is NodeClassRef -> true
        else -> false
    }

    private fun javaClassOfTy(t: Ty): Class<*> = when (val x = prune(t)) {
        is TCon -> when (x.name) {
            "Seq" -> ISeq::class.java
            else -> BUILTIN_CLASS[x.name] ?: Any::class.java
        }
        is TJava -> boxedOf(x.clazz)
        else -> Any::class.java
    }

    private fun javaTy(c: Class<*>): Ty = when (boxedOf(c)) {
        Integer::class.java -> INT
        java.lang.Double::class.java -> DOUBLE
        java.lang.Boolean::class.java -> BOOL
        String::class.java -> STRING
        java.lang.Long::class.java -> LONG
        java.lang.Float::class.java -> FLOAT
        java.lang.Short::class.java -> SHORT
        java.lang.Byte::class.java -> BYTE
        java.lang.Character::class.java -> CHAR
        Void::class.java -> UNIT
        CakeSeq::class.java, ISeq::class.java -> seq(TDyn)
        Any::class.java -> TDyn
        else -> if (c == Void.TYPE) UNIT else TJava(c)
    }
}

/** どの値にもあり、補完に出しても役に立たない Java のメソッド */
private val HIDDEN_METHODS = setOf("wait", "notify", "notifyAll", "getClass", "finalize", "describeConstable", "resolveConstantDesc", "cakeField")
