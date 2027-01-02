package org.crpth.cake.compile

import org.crpth.cake.*
import org.crpth.cake.node.*
import org.crpth.cake.func.*
import org.crpth.cake.type.*
import org.crpth.cake.CakeRuntime.Companion.typeOf
import java.io.File
import java.io.InputStreamReader
import java.util.IdentityHashMap
import java.util.Properties
import java.util.WeakHashMap
import kotlin.system.exitProcess

// ============================================================
// コンパイル済みコードの実行時サポート
//
// このファイルは java.lang.classfile を使わないので、配布する jar の実行には
// JDK 24 は要らない（生成するクラスは Java 17 形式）。
//
// 仕組み
//   ・プログラムの「ユニット」（ファイル本体、関数本体、namespace / 型の本体）ごとに、
//     CompiledUnit を実装したクラスを1つ生成する。
//   ・生成コードは、AST のノードを表 K から、ノードごとの付帯情報を表 A から引いて、
//     CakeRT の静的メソッドを呼ぶ。
//   ・K は「全ファイルの AST を決まった順で深さ優先にたどった、ノードの並び」。
//     jar の起動時は、同梱したソースをもう一度パースして同じ順でたどれば、同じ K ができる。
//     そのため、ノードを直列化する必要はない。
// ============================================================

/** 生成クラスが実装するインターフェース */
fun interface CompiledUnit {
    fun eval(r: CakeRuntime): Any
}

/**
 * 生成したプログラムの入口（表 K, A を持つクラスが実装する）。
 * 生成クラスの作成は、すべてこのクラスの中の new で行う（名前でクラスを探さない）。
 */
interface ProgramClasses {
    /** 表 K（ノード）と A（ノードごとの付帯情報）を入れる */
    fun install(k: Array<Any?>, a: Array<Any?>)
    /** ノード番号 i の領域・スコープ方式の関数（$U<i>） */
    fun unit(i: Int): CompiledUnit
    /** ファイル番号 i の直下（$F<i>） */
    fun fileUnit(i: Int): CompiledUnit
    /** ノード番号 i のレコード型の値（$R<i>）を、変換済みの値から作る */
    fun newRecord(i: Int, type: CakeTypeObject, values: Array<Any?>, ctor: String?, args: Array<Any?>): Any
}

/** 入口のクラスが、読み込まれたとき（静的初期化）に自分を登録する。名前で探したり new したりしない */
object ProgramRegistry {
    private val map = java.util.WeakHashMap<ClassLoader, HashMap<String, ProgramClasses>>()
    @JvmStatic fun register(entry: ProgramClasses) { synchronized(map) { map.getOrPut(entry.javaClass.classLoader) { HashMap() }[entry.javaClass.name] = entry } }
    /** name … 入口のクラスの名前（1つのクラスパスに、書き出した jar がいくつもあることがある）*/
    fun of(loader: ClassLoader, name: String): ProgramClasses =
        synchronized(map) { map[loader]?.get(name) } ?: error("生成したプログラムの入口が登録されていません")
}

/** 生成クラスを、初めて使うときに作る */
class UnitRef(make: () -> CompiledUnit) {
    val unit: CompiledUnit by lazy(make)
}

/** 子ノードを持つ、ユーザーが足したノード（CakeLinker.children がたどる） */
interface HasChildren {
    val children: List<INode>
}

/** 生成クラスを INode として扱う（namespace や型の本体に渡す） */
class CompiledNode(private val ref: UnitRef) : INode {
    override fun eval(r: CakeRuntime): Any = ref.unit.eval(r)
}

/** コンパイル済みの関数。CakeClosure と同じ規則でスコープを作る */
class CompiledClosure(
    private val rt: CakeRuntime,
    private val captured: Scope,
    val param: String?,
    private val body: UnitRef,
    override val selfChain: Int,
    private val paramType: CakeType? = null,   // 引数の型注釈（消去済み）
) : CakeFunction, SelfChained {
    override fun run(arg: Any): Any {
        val a = if (paramType == null) arg else paramType.coerce(arg) ?: throw RuntimeException(
            "型が合いません: 引数 ${param ?: "it"} は ${paramType.label} ですが ${typeOf(arg).label} が渡されました"
        )
        val saved = rt.scope
        val frame = Scope(captured)
        frame.returnable = param != null
        frame.running = true
        rt.scope = frame
        try {
            frame.declare(param ?: "it", Variable(false, paramType ?: typeOf(a), a))
            return body.unit.eval(rt)
        } catch (e: ReturnSignal) {
            if (e.target === frame) return e.value
            throw e
        } finally {
            frame.running = false
            rt.scope = saved
        }
    }
}

// ---------- 表 A に入れる付帯情報 ----------

class ClosureInfo(val param: String?, val unit: UnitRef, val selfChain: Int, val paramType: TypeExpr?)

/** 子の値をすでに計算済みのとき、その値を返すだけの葉 */
class ValueSlot : INode {
    var value: Any = Unit
    override fun eval(r: CakeRuntime): Any {
        val v = value
        value = Unit // 参照を残さない
        return v
    }
}

/** 子をスロットに差し替えたノード。生成コードが子を計算し、スロットに入れてから評価する */
class SlotInfo(val slots: List<ValueSlot>, val node: INode)

/** 組み込み（ルートスコープの名前）の参照を、ランタイムごとに1回だけ引く */
class BuiltinRef(val name: String) {
    private var value: Any? = null
    @Volatile private var owner: CakeRuntime? = null

    fun get(r: CakeRuntime, node: INode): Any {
        if (owner === r) return value!!
        var s = r.scope
        while (s.parent != null) s = s.parent
        val v = s.findLocal(name)?.getValue() ?: return node.evalAt(r) // 無ければ通常のエラーにする
        value = v
        owner = r
        return v
    }
}

class UseInfo(val fileIndex: Int, val unit: UnitRef, val libraryKey: String? = null)

// ---------- 生成コードから呼ぶ関数 ----------

object CakeRT {
    private val loaded = WeakHashMap<CakeRuntime, HashSet<Int>>()

    // 例外を、そのノードの位置つきの CakeError にする（evalAt と同じ規則）
    private inline fun <T> at(node: Any, block: () -> T): T = try {
        block()
    } catch (e: CakeError) {
        throw e
    } catch (e: ReturnSignal) {
        throw e
    } catch (e: CompiledReturn) {
        throw e // 外側の関数への return は、位置つきのエラーに包まない
    } catch (e: RuntimeException) {
        val p = (node as INode).pos ?: throw e
        throw CakeError(e.message ?: e.javaClass.simpleName, p, e)
    }

    @JvmStatic fun unit(): Any = Unit

    // ---- スコープを明示する版（JVM の変数方式では rt.scope を使わないので）----

    @JvmStatic fun scopeOf(rt: CakeRuntime): Scope = rt.scope

    private inline fun <T> inScope(rt: CakeRuntime, scope: Scope, block: () -> T): T {
        val saved = rt.scope
        rt.scope = scope
        try {
            return block()
        } finally {
            rt.scope = saved
        }
    }

    /** 解釈実行。末尾位置の呼び出しが返す TailCall は、ここで実行しきる */
    @JvmStatic fun evalNodeIn(rt: CakeRuntime, scope: Scope, node: Any): Any =
        inScope(rt, scope) { trampoline((node as INode).evalAt(rt)) }

    @JvmStatic fun getVarIn(scope: Scope, node: Any): Any = at(node) {
        val n = node as NodeVar
        scope.find(n.name)?.getValue() ?: throw RuntimeException(
            if (n.name == "Self") "Self は型の namespace の中でのみ使えます" else "未定義の変数: ${n.name}"
        )
    }

    @JvmStatic fun slot1In(v: Any, rt: CakeRuntime, scope: Scope, info: Any): Any =
        inScope(rt, scope) { slot1(v, rt, info) }

    @JvmStatic fun slot2In(v0: Any, v1: Any, rt: CakeRuntime, scope: Scope, info: Any): Any =
        inScope(rt, scope) { slot2(v0, v1, rt, info) }

    @JvmStatic fun useIn(rt: CakeRuntime, scope: Scope, info: Any, node: Any): Any =
        inScope(rt, scope) { use(rt, info, node) }

    @JvmStatic fun closureIn(rt: CakeRuntime, scope: Scope, info: Any): Any {
        val i = info as ClosureInfo
        return CompiledClosure(rt, scope, i.param, i.unit, i.selfChain, inScope(rt, scope) { i.paramType?.erase(rt) })
    }

    @JvmStatic fun fnParamType(rt: CakeRuntime, scope: Scope, info: Any): CakeType? =
        (info as FastFnInfo).paramTypeFor(rt, scope)

    @JvmStatic fun selfOf(rt: CakeRuntime): Any = rt.scope.find("Self")?.getValue() ?: Unit

    @JvmStatic fun childScope(scope: Scope): Scope = Scope(scope)

    @JvmStatic fun declareIn(scope: Scope, name: String, v: Any): Any {
        scope.declare(name, Variable(false, typeOf(v), v))
        return v
    }

    // ---- 静的に解決した Java の呼び出し ----

    @JvmStatic fun nativeError(e: Throwable, node: Any): RuntimeException {
        if (e is CakeError && e.trace.isEmpty()) e.addCallSite((node as INode).pos) // 関数型 interface から呼んだ関数の、戻り値などの間違い
        if (e is CakeError || e is ReturnSignal || e is CompiledReturn) return e as RuntimeException
        return CakeError("ネイティブのメソッドが例外を投げました: $e", (node as INode).pos, e)
    }

    /** 静的に決まったコンストラクタの中の例外 */
    @JvmStatic fun constructorError(e: Throwable, node: Any, name: String): RuntimeException {
        if (e is CakeError && e.trace.isEmpty()) e.addCallSite((node as INode).pos) // 関数型 interface から呼んだ関数の、戻り値などの間違い
        if (e is CakeError || e is ReturnSignal || e is CompiledReturn) return e as RuntimeException
        return CakeError("$name のコンストラクタが例外を投げました: $e", (node as INode).pos, e)
    }

    @JvmStatic fun nonNull(v: Any?): Any = v ?: Unit

    // ---- 呼び出し箇所ごとの invokeinterface ----

    /** i 番目の引数を渡す先が関数か（そうでなければ、位置つきのエラー）*/
    @JvmStatic fun fnOf(f: Any, node: Any, i: Int): CakeFunction =
        f as? CakeFunction ?: run {
            val msg = "${i + 1}個目の引数の適用先が関数ではありません: $f"
            throw (node as INode).pos?.let { CakeError(msg, it, null) } ?: RuntimeException(msg)
        }

    /** 呼び出しで起きた例外: Cake のエラーには呼び出し元を積み、それ以外は位置つきにする（call1 と同じ規則）*/
    @JvmStatic fun callError(e: Throwable, node: Any): RuntimeException {
        val n = node as INode
        return when (e) {
            is CakeError -> { e.addCallSite(n.pos); e }
            is ReturnSignal, is CompiledReturn -> e as RuntimeException
            is RuntimeException -> n.pos?.let { CakeError(e.message ?: e.javaClass.simpleName, it, e) } ?: e
            else -> n.pos?.let { CakeError(e.toString(), it, e) } ?: RuntimeException(e)
        }
    }

    // ---- 1回だけ実行される領域の let（cakeGlobals）と、obj$m ----

    /** `クラス`（型引数なし）: クラスは定数で渡される */
    @JvmStatic fun javaType(c: Class<*>): Any = CakeType.wrap(c, null)

    /** let f<型…>: 値 … 計算済みの値を、型引数を付けて宣言する */
    @JvmStatic fun declareOverload(v: Any, rt: CakeRuntime, scope: Scope, node: Any): Any =
        at(node) { inScope(rt, scope) { (node as NodeVarDecl).declare(rt, v) } }

    /** オーバーロードの呼び出し: 引数の実行時の型で候補を選んで、引数を順に渡す（NodeCall と同じ）*/
    @JvmStatic fun callOverloaded(rt: CakeRuntime, scope: Scope, args: Array<Any?>, node: Any): Any {
        val n = node as NodeCall
        val name = (n.target as NodeVar).name
        return at(node) {
            val v = scope.find(name) ?: throw RuntimeException("未定義の変数: $name")
            var f: Any = if (v is VariableOverloaded) {
                val site = n.overloadSite
                site?.find(v, args) ?: run {
                    val version = v.version
                    v.getValue(args.map { typeOf(it!!) }).also { n.overloadSite = OverloadSite.remember(site, v, version, args, it) }
                }
            } else v.getValue()
            for ((i, a) in args.withIndex()) {
                val fn = f as? CakeFunction ?: throw RuntimeException("${i + 1}個目の引数の適用先が関数ではありません: $f")
                f = fn.run(a!!)
            }
            f
        }
    }

    /** self の型が実装した trait のメンバー name の関数 */
    @JvmStatic fun traitFn(self: Any, name: String): Any = (self as CakeObject).type.traitMember(name)

    /** trait の interface のメソッドの中身: self の型が実装したメンバーに、引数と self を渡す */
    @JvmStatic fun invokeTrait(self: Any, name: String, args: Array<Any?>): Any {
        var f: Any = (self as CakeObject).type.traitMember(name)
        for (a in args) f = (f as? CakeFunction ?: throw RuntimeException("関数ではありません: $f")).run(a!!)
        return (f as? CakeFunction ?: throw RuntimeException("関数ではありません: $f")).run(self)
    }

    // ---- 継承 ----

    /** let T: […] <- U[式, …]: 親の引数を計算する関数を、型に渡す */
    @JvmStatic fun withSuper(type: Any, fn: Any): Any { (type as CakeTypeObject).superArgs = fn; return type }

    /** 静的に決まった、Java の親のコンストラクタ（記述子と、引数の型の箱のクラス）*/
    @JvmStatic fun withConstructor(type: Any, desc: String, params: Array<Class<*>>): Any {
        (type as CakeTypeObject).javaCtor = desc to params.toList()
        return type
    }

    /** Java から呼ばれたメソッド: self の型のメンバーに、引数と self を渡す（null は Unit）*/
    @JvmStatic fun callOverride(self: Any, name: String, args: Array<Any?>): Any {
        var f: Any = (self as CakeObject).type.member(name)
        for (a in args.map { it ?: Unit } + self) f = (f as? CakeFunction ?: throw RuntimeException("関数ではありません: $f")).run(a)
        return f
    }

    /** Java のクラスを継承した型の equals と hashCode: Eq や Hash を実装していなければ null */
    @JvmStatic fun eqOrNull(self: Any, other: Any?): Any? = if (self === other) true else org.crpth.cake.node.Operators.equal(self, other)
    @JvmStatic fun hashOrNull(self: Any): Any? = org.crpth.cake.node.Operators.hash(self as CakeObject)

    /** その値を、Java のメソッドの戻り値の型にする（Unit は null）*/
    @JvmStatic fun overrideResult(v: Any, type: Class<*>, name: String): Any? =
        toJavaArg(v, type) ?: if (v === Unit && !isNumeric(type) && type != java.lang.Boolean::class.java) null
            else throw RuntimeException("型が合いません: $name の戻り値は ${type.simpleName} ですが ${typeOf(v).label} でした")

    /** @Trait { … } の本体を実行したあと: 検査し、既定の実装を写し、実装したことを記録する */
    @JvmStatic fun implementTrait(trait: Any, rt: CakeRuntime, scope: Scope, node: Any): Any =
        at(node) { org.crpth.cake.node.implementTrait(rt, scope, trait, node as NodeImpl) }

    @JvmStatic fun setGlobal(v: Any, rt: CakeRuntime, index: Int): Any {
        rt.cakeGlobals[index] = v
        return v
    }

    /** ファイルの直下の var: 名前で宣言した Variable を表に入れる（以後の読み書きはこの箱を直接使う）*/
    @JvmStatic fun setGlobalVar(v: Any, rt: CakeRuntime, scope: Scope, name: String, index: Int): Any {
        rt.cakeGlobals[index] = scope.findLocal(name)
        return v
    }

    @JvmStatic fun varGet(variable: Any): Any = (variable as Variable).value

    /** var への代入（NodeAssign と同じ検査）*/
    @JvmStatic fun varSet(value: Any, variable: Any, node: Any): Any = at(node) {
        val v = variable as Variable
        val n = node as NodeAssign
        if (!v.mutable) throw RuntimeException("val には再代入できません: ${n.name}")
        val c = v.type.coerce(value) ?: throw RuntimeException(
            "型が合いません: ${n.name} は ${v.type.label} ですが ${typeOf(value).label} が代入されました"
        )
        v.value = c
        c
    }

    /** obj$m（m は namespace のメンバー）: self が最後なら残りの引数を待つ関数、そうでなければ obj を渡した結果 */
    @JvmStatic fun dollarApply(f: Any, obj: Any, selfChain: Int, node: Any): Any = at(node) {
        val fn = f as? CakeFunction ?: throw RuntimeException("${(node as NodeDollar).name} は関数ではないので、obj\$${node.name} とは書けません")
        if (selfChain >= 2) return@at BoundSelf(fn, selfChain - 1, obj)
        try {
            fn.run(obj)
        } catch (e: CakeError) {
            e.addCallSite((node as INode).pos)
            throw e
        }
    }

    /** (a, b) ~ obj$m: m(a)(b)(obj) を、途中の BoundSelf を作らずに呼ぶ */
    @JvmStatic fun applySelf(f: Any, args: Array<Any?>, obj: Any, node: Any): Any = at(node) {
        var cur: Any = f
        try {
            for (a in args) cur = (cur as? CakeFunction ?: throw RuntimeException("関数ではありません: $cur")).run(a ?: Unit)
            (cur as? CakeFunction ?: throw RuntimeException("関数ではありません: $cur")).run(obj)
        } catch (e: CakeError) {
            e.addCallSite((node as INode).pos)
            throw e
        }
    }

    // ---- JVM の変数 ----

    // プリミティブで持つ変数へ入れる前の検査（型検査を Dyn ですり抜けた値をここで止める）
    private fun notA(v: Any, type: String, node: Any): RuntimeException =
        CakeError("型が合いません: $type のはずの値が ${typeOf(v).label} でした", (node as INode).pos)

    @JvmStatic fun unboxInt(v: Any, node: Any): Int = v as? Int ?: throw notA(v, "Int", node)

    // 広い型の場所の狭い型の値は広げる（宣言・代入と同じ）
    @JvmStatic fun unboxDouble(v: Any, node: Any): Double =
        v as? Double ?: widen(v, java.lang.Double.TYPE) as Double? ?: throw notA(v, "Double", node)

    @JvmStatic fun unboxLong(v: Any, node: Any): Long =
        v as? Long ?: widen(v, java.lang.Long.TYPE) as Long? ?: throw notA(v, "Long", node)

    @JvmStatic fun unboxFloat(v: Any, node: Any): Float =
        v as? Float ?: widen(v, java.lang.Float.TYPE) as Float? ?: throw notA(v, "Float", node)

    @JvmStatic fun unboxShort(v: Any, node: Any): Short =
        v as? Short ?: widen(v, java.lang.Short.TYPE) as Short? ?: throw notA(v, "Short", node)

    @JvmStatic fun unboxByte(v: Any, node: Any): Byte = v as? Byte ?: throw notA(v, "Byte", node)

    @JvmStatic fun unboxChar(v: Any, node: Any): Char = v as? Char ?: throw notA(v, "Char", node)

    /** Java の float の引数: Double も受け取る */
    @JvmStatic fun floatArg(v: Any, node: Any): Float = if (v is Double) v.toFloat() else unboxFloat(v, node)

    /** Java の、数の箱（java.lang.Long など）の引数 */
    @JvmStatic fun boxedArg(v: Any, type: Class<*>, node: Any): Any = toJavaArg(v, type) ?: throw notA(v, type.simpleName, node)

    // ---- && と || ----

    @JvmStatic fun logicArg(v: Any, node: Any, left: Boolean): Boolean = v as? Boolean ?: run {
        val n = node as NodeLogic
        throw CakeError("${n.op} の${if (left) "左辺" else "右辺"}は Bool である必要があります（渡された値: ${typeOf(v).label}）", n.pos)
    }

    // ---- 引数をまとめて渡す呼び出し（Java のメソッド）----

    /** (…) ~ obj$m の obj$m: Java のメソッドなら、引数を受け取ってから選ぶ関数 */
    @JvmStatic fun dollarCallee(obj: Any, rt: CakeRuntime, scope: Scope, node: Any): Any =
        at(node) { inScope(rt, scope) { (node as NodeDollar).access(rt, obj, called = true) } }

    /** @Seq を実装したレコードの obj\$m に引数を渡す */
    @JvmStatic fun seqDollar(args: Array<Any?>, obj: Any, rt: CakeRuntime, scope: Scope, dollar: Any, node: Any): Any {
        val f = at(dollar) { inScope(rt, scope) { (dollar as NodeDollar).access(rt, obj, called = args.isNotEmpty()) } }
        return if (args.isEmpty()) f else at(node) { applyAll(f, args.map { it!! }) }
    }

    @JvmStatic fun applyMulti(f: Any, args: Array<Any?>, node: Any): Any = at(node) {
        try {
            (f as MultiArg).applyAll(args.map { it!! })
        } catch (e: CakeError) {
            e.addCallSite((node as INode).pos)
            throw e
        }
    }

    // ---- Maybe への箱詰め ----

    @JvmStatic fun maybeNull(): Any = BuiltinMaybe.nullValue

    /** 型が Maybe などの引数や戻り値。kind は包み方（Boxes）。末尾呼び出しなら、その結果を包む */
    @JvmStatic fun boxMaybe(v: Any, kind: String): Any {
        return Boxes.box(v, kind)
    }

    /** Box を実装した型（番号で表の定義を引く）を含む箱詰め */
    @JvmStatic fun boxUser(v: Any, kind: String, rt: CakeRuntime, nodes: Array<Any?>): Any = Boxes.boxUser(v, kind) { i ->
        rt.boxTypes[(nodes[i] as NodeRecordType).fields] ?: throw RuntimeException("型がまだ定義されていません")
    }

    /** throws の付いた Java のメソッドの値と例外 */
    @JvmStatic fun resultValue(v: Any): Any = BuiltinResult.value(v)
    @JvmStatic fun resultFailure(e: Throwable): Any = BuiltinResult.failure(e)

    @JvmStatic fun dropped(v: Any?, rt: CakeRuntime, node: Any) { if (v is ResultError || v is MaybeValue) Boxes.dropped(v, rt, node) }

    // ---- レコードのコピー ----

    /** [x: v, …] を関数の値にする（type は型の値か null）*/
    @JvmStatic fun copyFn(type: Any?, values: Array<Any?>, node: Any): Any =
        (node as NodeCopy).copyFunction(type, values.map { it!! })

    /** look\$bins: v の look の値 */
    @JvmStatic fun nestedCopy(f: Any): Any = NestedCopy(f as CakeFunction)

    @JvmStatic fun copy(r: Any, type: Any?, values: Array<Any?>, copy: Any, node: Any): Any =
        at(node) { copyRecord(r, type, (copy as NodeCopy).fields.map { it.first }, values.map { it!! }) }

    @JvmStatic fun copyError(r: Any, name: String, node: Any): RuntimeException =
        CakeError("$name の値が必要です（渡された値: ${typeOf(r).label}）", (node as INode).pos)

    /** レコード r の k 番目のフィールドに入れる値 */
    @JvmStatic fun fieldValue(v: Any, r: Any, k: Int, node: Any): Any = at(node) { coerceField((r as CakeObject).type, k, v) }

    /** trait の let x@Int のようなメンバーの値 */
    @JvmStatic fun traitProp(self: Any, name: String): Any = (self as CakeObject).type.traitMember(name)

    @JvmStatic fun unboxBool(v: Any, node: Any): Boolean = v as? Boolean ?: throw notA(v, "Bool", node)

    @JvmStatic fun newCell(v: Any?): Any = Cell(v, null)

    @JvmStatic fun cellPut(v: Any, cell: Any) { (cell as Cell).v = v }

    // ---- match ----

    /** v がバリアント name か（enum が null なら、v の enum のバリアントを名前で見る）。fields はパターンのフィールドの数（見ないなら -1）*/
    /** Patterns.fields と同じ（names は , で区切ったフィールドの名前）*/
    @JvmStatic fun patternFields(v: Any, enum: Any?, type: Any?, name: String, count: Int, names: String?, node: Any): Array<Any?>? {
        val pos = ((node as NodeCall).target as INode).pos
        if (enum != null && enum !is CakeEnum) throw CakeError("enum ではありません: $enum", pos)
        return try { Patterns.fields(v, enum, type, name, count, names?.split(',')) }
        catch (e: RuntimeException) { throw if (e is CakeError) e else CakeError(e.message ?: "match", pos) }
    }

    @JvmStatic fun seqParts(v: Any, front: Int, back: Int, rest: Boolean): Array<Any?>? = Patterns.seqParts(v, front, back, rest)
    @JvmStatic fun isRecord(v: Any, type: Any): Boolean = Patterns.isRecord(v, type)
    @JvmStatic fun dictGet(v: Any, k: Any): Any? = Patterns.dictGet(v, k)

    /** match の枝の条件 */
    @JvmStatic fun guard(v: Any, node: Any): Boolean = v as? Boolean ?: throw CakeError(
        "match の条件は Bool である必要があります（渡された値: ${CakeRuntime.typeOf(v).label}）", (node as INode).pos)

    @JvmStatic fun isMatrix(v: Any, type: Any, rows: Int, cols: Int): Boolean = Matrices.matches(v, type, rows, cols)
    @JvmStatic fun matrixSlot(v: Any, size: Boolean, i: Int): Any = Matrices.slot(v, size, i)
    @JvmStatic fun matrixSame(v: Any, size: Boolean, i: Int, j: Int): Boolean = cakeEquals(Matrices.slot(v, size, i), Matrices.slot(v, size, j))

    @JvmStatic fun litEq(v: Any, lit: Any): Boolean = cakeEquals(lit, v)

    /** 静的に網羅を検査できなかった match: 実行時に検査する */
    @JvmStatic fun matchCheck(v: Any, node: Any) {
        val m = (node as NodeCall).target as NodeMatch
        try {
            checkExhaustive(m.arms, v) { false }
        } catch (e: RuntimeException) {
            if (e is CakeError) throw e
            throw CakeError(e.message ?: "match", m.pos)
        }
    }

    @JvmStatic fun matchFail(v: Any, node: Any): Throwable = CakeError("match: どのパターンにも合いません: $v", ((node as NodeCall).target as INode).pos)

    @JvmStatic fun cellGet(cell: Any, node: Any): Any =
        (cell as Cell).v ?: throw CakeError("未定義の変数: ${(node as NodeVar).name}", node.pos)

    /** let / var の初期値: 型注釈があれば変換・検査し、レコード型なら名前を付ける（NodeVarDecl と同じ） */
    @JvmStatic fun declValue(v: Any, scope: Scope, rt: CakeRuntime, node: Any): Any = at(node) {
        val n = node as NodeVarDecl
        if (v is CakeTypeObject && v.name == null) v.name = scope.prefix + n.name
        if (v is CakeEnum && v.name == null) v.name = scope.prefix + n.name
        if (v is CakeTrait && v.name == null) v.name = scope.prefix + n.name
        val type = inScope(rt, scope) { n.declaredType(rt) } ?: return@at v
        type.coerce(v) ?: throw RuntimeException(
            "型が合いません: ${n.name} は ${type.label} ですが ${typeOf(v).label} が渡されました"
        )
    }

    /** var の型（代入の検査に使う） */
    @JvmStatic fun declType(v: Any, scope: Scope, rt: CakeRuntime, node: Any): Any = at(node) {
        inScope(rt, scope) { (node as NodeVarDecl).declaredType(rt) } ?: CakeRuntime.varTypeOf(v)
    }

    @JvmStatic fun cellDecl(v: Any, cell: Any, scope: Scope, rt: CakeRuntime, node: Any): Any {
        val c = cell as Cell
        val nv = declValue(v, scope, rt, node)
        c.v = nv
        if ((node as NodeVarDecl).mutable) c.t = declType(nv, scope, rt, node) as CakeType
        return nv
    }

    private fun coerceAssign(v: Any, type: CakeType?, node: Any): Any = at(node) {
        if (type == null) v
        else type.coerce(v) ?: throw RuntimeException(
            "型が合いません: ${(node as NodeAssign).name} は ${type.label} ですが ${typeOf(v).label} が代入されました"
        )
    }

    @JvmStatic fun assignLocal(v: Any, type: Any?, node: Any): Any = coerceAssign(v, type as CakeType?, node)

    @JvmStatic fun assignCell(v: Any, cell: Any, node: Any): Any {
        val c = cell as Cell
        val nv = coerceAssign(v, c.t, node)
        c.v = nv
        return nv
    }

    @JvmStatic fun immutable(node: Any): RuntimeException =
        CakeError("let には再代入できません: ${(node as NodeAssign).name}", node.pos)

    // ---- return ----

    @JvmStatic fun ret(value: Any, tok: Any): RuntimeException = CompiledReturn(tok, value)

    @JvmStatic fun scopeReturn(value: Any, scope: Scope, node: Any): RuntimeException = at(node) {
        val target = scope.returnTarget()
            ?: throw RuntimeException("return は引数付きの関数 { x | ... } の中でのみ使えます")
        if (!target.running) throw RuntimeException("return: 戻り先の関数は既に終了しています")
        ReturnSignal(target, value)
    }

    /** 解釈実行に任せる（未対応のノード、変数、namespace など） */
    @JvmStatic fun evalNode(rt: CakeRuntime, node: Any): Any = trampoline((node as INode).evalAt(rt))

    @JvmStatic fun builtin(rt: CakeRuntime, ref: Any, node: Any): Any = (ref as BuiltinRef).get(rt, node as INode)

    @JvmStatic fun closure(rt: CakeRuntime, info: Any): Any {
        val i = info as ClosureInfo
        return CompiledClosure(rt, rt.scope, i.param, i.unit, i.selfChain, i.paramType?.erase(rt))
    }

    // ---- 呼び出し（NodeCall と同じ規則）----

    @JvmStatic fun call1(arg: Any, f: Any, node: Any): Any = at(node) { applyArg(f, arg, 0, node as INode) }

    @JvmStatic fun callN(args: Array<Any?>, f: Any, node: Any): Any = at(node) {
        var cur: Any = f
        for (i in args.indices) cur = applyArg(cur, args[i] ?: Unit, i, node as INode)
        cur
    }

    private fun applyArg(f: Any, a: Any, i: Int, node: INode): Any {
        val fn = f as? CakeFunction
            ?: throw RuntimeException("${i + 1}個目の引数の適用先が関数ではありません: $f")
        try {
            return fn.run(a)
        } catch (e: CakeError) {
            e.addCallSite(node.pos)
            throw e
        }
    }

    // ---- 演算子 ----

    @JvmStatic fun binop(l: Any, r: Any, rt: CakeRuntime, node: Any): Any = at(node) {
        if (l is Int && r is Int) {
            when (node) {
                is NodePlus -> return@at l + r
                is NodeMinus -> return@at l - r
                is NodeTimes -> return@at l * r
                is NodeLt -> return@at l < r
                is NodeGt -> return@at l > r
                is NodeLe -> return@at l <= r
                is NodeGe -> return@at l >= r
                is NodeEq -> return@at l == r
                is NodeNeq -> return@at l != r
            }
        }
        (node as AbsNodeBinaryOp).eval(rt, l, r)
    }

    /** Int の割り算。0 除算をノードの位置つきのエラーにする */
    @JvmStatic fun idiv(a: Int, b: Int, node: Any): Int = at(node) { a / b }

    @JvmStatic fun imod(a: Int, b: Int, node: Any): Int = at(node) { a % b }
    @JvmStatic fun ldiv(a: Long, b: Long, node: Any): Long = at(node) { a / b }
    @JvmStatic fun lmod(a: Long, b: Long, node: Any): Long = at(node) { a % b }
    @JvmStatic fun roundDouble(v: Double): Int = roundToInt(v)

    /** (a, _, c) ~ f: _ の数だけ引数を待つ関数。args の null が _ の場所 */
    @JvmStatic fun partial(f: Any, args: Array<Any?>, node: Any): Any {
        val first = f as? CakeFunction ?: run {
            val msg = "部分適用先が関数ではありません $f"
            throw (node as INode).pos?.let { CakeError(msg, it) } ?: RuntimeException(msg)
        }
        return function(args.count { it == null }) { list ->
            val it = list.iterator()
            if (first is MultiArg) return@function first.applyAll(args.map { a -> a ?: it.next() })
            var cur: Any = first
            for ((i, a) in args.withIndex()) {
                val arg = a ?: it.next()
                cur = (cur as? CakeFunction)?.run(arg) ?: throw RuntimeException("${i + 1}個目の引数の適用先が関数ではありません: $cur")
            }
            cur
        }
    }

    // ---- 末尾呼び出し ----

    /** 末尾位置の呼び出し: 末尾呼び出しできる関数なら TailCall を返す（呼び出し元の run が実行する）*/
    @JvmStatic fun tailCall(f: CakeFunction, arg: Any): Any =
        if (f is TailCapable) TailCall(f, arg) else f.run(arg)

    @JvmStatic fun trampoline(v: Any): Any = if (v is TailCall) org.crpth.cake.func.trampoline(v) else v

    @JvmStatic fun seqOfOne(x: Any): Any = org.crpth.cake.seqOfOne(x)

    /** irange の引数（Int のはずの値） */
    @JvmStatic fun toInt(v: Any, node: Any): Int = at(node) { v as Int }

    // ---- 子をスロットに差し替えたノード ----

    @JvmStatic fun slot1(v: Any, rt: CakeRuntime, info: Any): Any {
        val s = info as SlotInfo
        s.slots[0].value = v
        return s.node.evalAt(rt)
    }

    @JvmStatic fun slot2(v0: Any, v1: Any, rt: CakeRuntime, info: Any): Any {
        val s = info as SlotInfo
        s.slots[0].value = v0
        s.slots[1].value = v1
        return s.node.evalAt(rt)
    }

    // ---- use ----

    @JvmStatic fun markLoaded(rt: CakeRuntime, fileIndex: Int) {
        synchronized(loaded) { loaded.getOrPut(rt) { HashSet() }.add(fileIndex) }
    }

    @JvmStatic fun use(rt: CakeRuntime, info: Any, node: Any): Any {
        val u = info as UseInfo
        val set = synchronized(loaded) { loaded.getOrPut(rt) { HashSet() } }
        if (!set.add(u.fileIndex)) return Unit // 読み込み済み（循環もここで止まる）
        // 同梱のライブラリは、prelude などインタプリタが読み込んだものとも重ならないようにする
        if (u.libraryKey != null && !rt.markLibraryLoaded(u.libraryKey)) return Unit
        try {
            u.unit.unit.eval(rt)
        } catch (e: CakeError) {
            set.remove(u.fileIndex)
            e.addCallSite((node as INode).pos)
            throw e
        } catch (e: Throwable) {
            set.remove(u.fileIndex)
            throw e
        }
        return Unit
    }

    // ---- if / for / loop のインライン化 ----

    @JvmStatic fun ifTest(cond: Any, hasElse: Boolean, node: Any): Boolean = at(node) {
        if (hasElse) cond == true
        else cond as? Boolean
            ?: throw RuntimeException("if の条件は Bool である必要があります（渡された値: ${typeOf(cond).label}）")
    }

    @JvmStatic fun iter(v: Any, node: Any): Iterator<*> = at(node) {
        elementsOf(v)?.iterator() ?: throw RuntimeException("$v is not iterable!") // インタプリタの for と同じ
    }

    @JvmStatic fun isTrue(v: Any): Boolean = BuiltinMaybe.unwrap(v) == true

    /** インライン化した { ... } の呼び出しスコープを作る。戻り値は元のスコープ */
    @JvmStatic fun pushFrame(rt: CakeRuntime, name: String, value: Any?, returnable: Boolean): Any {
        val saved = rt.scope
        val frame = Scope(saved)
        frame.returnable = returnable
        frame.running = true
        val v = value ?: Unit
        frame.declare(name, Variable(false, typeOf(v), v))
        rt.scope = frame
        return saved
    }

    @JvmStatic fun popFrame(value: Any, rt: CakeRuntime, saved: Any): Any {
        rt.scope.running = false
        rt.scope = saved as Scope
        return value
    }
}

// ============================================================
// ソースの集合（ファイルから / jar のリソースから）
// ============================================================

interface CakeSourceSet {
    val mainKey: String
    /** (表示名, 本文) */
    fun read(key: String): Pair<String, String>
    /** fromKey のファイルにある `use path` が指すファイルのキー */
    fun resolve(fromKey: String, path: String): String
}

class FileSourceSet(main: File) : CakeSourceSet {
    private val root: File = main.canonicalFile.parentFile
    override val mainKey: String = main.canonicalPath

    override fun read(key: String): Pair<String, String> {
        libraryName(key)?.let { name ->
            val text = CakeRuntime::class.java.getResourceAsStream("/$name")?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: throw RuntimeException("同梱のライブラリが見つかりません: $name")
            return key to text
        }
        val f = File(key)
        return f.relativeToOrSelf(root).invariantSeparatorsPath to f.readText()
    }

    /** 同梱のライブラリ。なければファイル（インタプリタの use と同じ規則。キーは "<PRELUDE name.cake>"）*/
    override fun resolve(fromKey: String, path: String): String {
        CakeLibrary.find(path)?.let { return CakeLibrary.key(it) }
        val name = if (path.endsWith(".cake")) path else "$path.cake"
        if (libraryName(fromKey) == null) {
            val f = File(name).let { if (it.isAbsolute) it else File(File(fromKey).parentFile, name) }
            if (f.isFile) return f.canonicalPath
        }
        throw RuntimeException("use: ファイルが見つかりません: $path")
    }

    private fun libraryName(key: String): String? =
        key.takeIf { it.startsWith("<PRELUDE ") && it.endsWith(">") }?.removePrefix("<PRELUDE ")?.removeSuffix(">")
}

/** jar の cake/<入口のクラス>/program.properties と cake/<入口のクラス>/<番号>.cake から読む */
class ResourceSourceSet private constructor(private val props: Properties, private val loader: ClassLoader, private val dir: String) : CakeSourceSet {
    companion object {
        fun dir(entry: String) = "cake/$entry"
        fun load(loader: ClassLoader, entry: String): ResourceSourceSet {
            val name = dir(entry) + "/program.properties"
            val stream = loader.getResourceAsStream(name) ?: throw RuntimeException("$name が見つかりません")
            return ResourceSourceSet(Properties().also { p -> stream.use { p.load(InputStreamReader(it, Charsets.UTF_8)) } }, loader, dir(entry))
        }
    }

    override val mainKey = "0"

    override fun read(key: String): Pair<String, String> {
        val text = loader.getResourceAsStream("$dir/$key.cake")?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw RuntimeException("同梱されたソースが見つかりません: $key")
        return props.getProperty("file.$key.name", key) to text
    }

    override fun resolve(fromKey: String, path: String): String =
        props.getProperty("use.$fromKey.$path")
            ?: throw RuntimeException("use: 同梱されていないファイルです: $path")
}

// ============================================================
// AST の収集とリンク
// ============================================================

class SourceUnit(val key: String, val display: String, val text: String, val ast: NodeBlock)

class ProgramAst(
    val files: List<SourceUnit>,
    val nodes: List<INode>,                     // 表 K（決まった順の深さ優先）
    val index: IdentityHashMap<INode, Int>,
    val useTarget: IdentityHashMap<INode, Int>, // NodeUse → ファイル番号
    val uses: List<Triple<Int, String, Int>>,   // (元のファイル, パス, 先のファイル)
    val declared: Set<String>,                  // プログラムのどこかで宣言される名前
) {
    /** jar に書き出すとき: 型のノードの番号 → Java での名前（shop.Item）。なければ番号の名前 */
    var javaNames: Map<Int, String> = emptyMap()
}

object CakeLinker {

    // ---- 子ノードの列挙（フィールドを名前順に見る。順序が決まっていればよい）----

    /**
     * 子ノード（決まった順）。ノードの種類ごとに書く（リフレクションは使わない）。
     * ユーザーが足したノードは、HasChildren を実装すれば子をたどれる（しなければ子なしとみなす）。
     */
    fun children(n: INode): List<INode> = when (n) {
        is NodeBlock -> n.children
        // v ~ match { … } の match は、子としてはたどらない（値として使う match の lambda から循環するため）
        is NodeCall -> (n.target as? NodeMatch)?.takeIf { n.args.size == 1 }?.let { m -> n.args + m.arms.flatMap { (p, b, g) -> prefixes(p) + listOfNotNull(g) + b } }
            ?: (listOf(n.target) + n.args)
        is NodeMatch -> listOf(n.lambda)
        is NodePatternDecl -> prefixes(n.pattern) + n.init
        is NodeVar -> n.typeArgs.orEmpty()
        is NodeVarDecl -> n.typeArgs + n.init
        is NodeAssign -> listOf(n.valueNode)
        is NodeFunction -> listOf(n.block)
        is NodeReturn -> listOfNotNull(n.value)
        is AbsNodeBinaryOp -> listOf(n.left, n.right)
        is NodeQuestion -> listOf(n.left, n.right)
        is NodeCompose -> listOf(n.left, n.right)
        is NodeLogic -> listOf(n.left, n.right)
        is NodeCopy -> listOfNotNull(n.type) + n.fields.map { it.second }
        is NodeNestedCopy -> listOf(n.copy)
        is NodeDollarSubject -> listOf(n.self, n.it)
        is NodeMember -> listOf(n.target) + n.typeArgNodes.orEmpty()
        is NodeDollar -> listOfNotNull(n.target) + n.typeArgNodes.orEmpty()
        is NodeDestructure -> listOf(n.init)
        is NodeNamespace -> listOf(n.body)
        is NodeRecordType -> n.fields.map { it.second } + n.impls.map { it.first } + listOfNotNull(n.parent?.type, n.parent?.fn, n.body)
        is NodeSeq -> n.items
        is NodeTuple -> n.items
        is NodeClassRef -> n.paramNodes.orEmpty()
        is HasChildren -> n.children
        else -> emptyList() // NodeConst、NodeUse、NodeTypeExpr など
    }

    // ---- 子をスロットに差し替えて計算するノード（生成コードとリンクで共通の規則）----

    /** 差し替える子（1つか2つ）。対象外なら null */
    fun slotChildren(n: INode): List<INode>? = when (n) {
        is NodeVarDecl -> listOf(n.init)
        is NodeAssign -> listOf(n.valueNode)
        is NodeReturn -> n.value?.let { listOf(it) }
        is NodeMember -> listOf(n.target)
        is NodeDollar -> n.target?.let { listOf(it) }
        is NodeDestructure -> listOf(n.init)
        is NodePatternDecl -> listOf(n.init)
        is NodeCompose -> listOf(n.left, n.right)
        is NodeDollarSubject -> listOf(n.self, n.it)
        else -> null
    }

    private fun rebuild(n: INode, s: List<ValueSlot>): INode = when (n) {
        is NodeVarDecl -> NodeVarDecl(n.name, n.mutable, n.typeArgs, s[0], n.typeAnn, n.literal)
        is NodeAssign -> NodeAssign(n.name, s[0])
        is NodeReturn -> NodeReturn(s[0])
        is NodeMember -> NodeMember(s[0], n.name, n.typeArgNodes)
        is NodeDollar -> NodeDollar(s[0], n.name, n.typeArgNodes, n.viaSuper)
        is NodeDestructure -> NodeDestructure(n.names, n.mutable, s[0])
        is NodePatternDecl -> NodePatternDecl(n.pattern, s[0])
        is NodeCompose -> NodeCompose(s[0], s[1])
        is NodeDollarSubject -> NodeDollarSubject(s[0], s[1], n.name)
        else -> error("rebuild できません: ${n.javaClass.simpleName}")
    }.also { it.pos = n.pos }

    /** 引数付きの { x | ... } を、self で終わるカリー化の長さ（selfChainLength と同じ） */
    fun selfChainOf(fn: NodeFunction): Int {
        var cur = fn
        var n = 1
        while (cur.paramName != "self") {
            val inner = cur.block.children.singleOrNull() as? NodeFunction
            if (inner == null || inner.paramName == null) return 0
            cur = inner
            n++
        }
        return n
    }

    /** return が、この本体の外（引数付きの関数）へ抜けうるか */
    fun returnsOut(n: INode): Boolean = when (n) {
        is NodeReturn -> true
        is NodeFunction -> n.paramName == null && children(n).any(::returnsOut) // 引数なしの { } は素通し
        else -> children(n).any(::returnsOut)
    }

    fun isBuiltinCall(t: INode, name: String, builtins: Set<String>) =
        t is NodeVar && t.name == name && name in builtins

    private fun blockLiteral(x: INode): NodeFunction? = (x as? NodeFunction)?.takeIf { it.paramName == null }

    class IfShape(val cond: INode, val thenFn: NodeFunction, val elseFn: NodeFunction?)

    /** cond ~ if { A }  /  cond ~ if { A } { B } */
    fun ifShape(n: NodeCall, builtins: Set<String>): IfShape? {
        if (n.args.size != 1) return null
        val t = n.target as? NodeCall ?: return null
        if (!isBuiltinCall(t.target, "if", builtins) || t.args.size !in 1..2) return null
        val thenFn = blockLiteral(t.args[0]) ?: return null
        val elseFn = if (t.args.size == 2) blockLiteral(t.args[1]) ?: return null else null
        return IfShape(n.args[0], thenFn, elseFn)
    }

    /** xs ~ for { x | ... }（本体から return で抜けない場合だけ）→ (xs, 本体) */
    fun forShape(n: NodeCall, builtins: Set<String>): Pair<INode, NodeFunction>? {
        if (n.args.size != 1) return null
        val t = n.target as? NodeCall ?: return null
        if (!(isBuiltinCall(t.target, "for", builtins) || isBuiltinCall(t.target, "repeat", builtins)) || t.args.size != 1) return null
        val fn = t.args[0] as? NodeFunction ?: return null
        if (fn.block.children.any(::returnsOut)) return null
        return n.args[0] to fn
    }

    /** n ~ repeat { i | … }（forShape の形のもの）か */
    fun isRepeat(n: NodeCall, builtins: Set<String>): Boolean =
        (n.target as? NodeCall)?.let { isBuiltinCall(it.target, "repeat", builtins) } == true

    /** (a, b) ~ irange → (a, b) */
    fun irangeShape(xs: INode, builtins: Set<String>): Pair<INode, INode>? {
        if (xs !is NodeCall || !isBuiltinCall(xs.target, "irange", builtins) || xs.args.size != 2) return null
        return xs.args[0] to xs.args[1]
    }

    /** loop { ... } */
    fun loopShape(n: NodeCall, builtins: Set<String>): NodeFunction? {
        if (!isBuiltinCall(n.target, "loop", builtins) || n.args.size != 1) return null
        return blockLiteral(n.args[0])
    }

    fun unitName(prefix: String, nodeIndex: Int) = "$prefix\$U$nodeIndex"
    fun fileUnitName(prefix: String, fileIndex: Int) = "$prefix\$F$fileIndex"
    fun recordClassName(prefix: String, nodeIndex: Int, p: ProgramAst) = p.javaNames[nodeIndex] ?: "$prefix\$R$nodeIndex"

    // ---- 収集 ----

    /** imports … 対話モードで、前の入力から引き継ぐ use（読み終えると、今回の分も入る）*/
    fun collect(src: CakeSourceSet, imports: Imports? = null): ProgramAst {
        val files = ArrayList<SourceUnit>()
        val fileIndex = HashMap<String, Int>()
        val nodes = ArrayList<INode>()
        val index = IdentityHashMap<INode, Int>()
        val useTarget = IdentityHashMap<INode, Int>()
        val uses = ArrayList<Triple<Int, String, Int>>()
        val declared = HashSet<String>()

        // use したファイルが宣言する名前を、構文解析から調べるため（use java.awt.* より優先する）
        fun reader(key: String): UseReader = UseReader { path ->
            try { src.resolve(key, path).let { src.read(it).second to reader(it) } } catch (_: RuntimeException) { null }
        }

        fun load(key: String): Int = fileIndex.getOrPut(key) {
            val (display, text) = src.read(key)
            files += SourceUnit(key, display, text, CakeParser(text, display, reader(key), imports.takeIf { key == src.mainKey }).parse())
            files.size - 1
        }

        load(src.mainKey)
        var f = 0
        while (f < files.size) {
            val file = files[f]
            val stack = ArrayDeque<INode>()
            stack.addLast(file.ast)
            while (stack.isNotEmpty()) {
                val n = stack.removeLast()
                if (index.containsKey(n)) continue
                index[n] = nodes.size
                nodes += n
                when (n) {
                    is NodeUse -> {
                        val key = try { src.resolve(file.key, n.path) } catch (e: RuntimeException) { throw CakeError(e.message ?: "use: $e", n.pos, e) }
                        val t = load(key)
                        useTarget[n] = t
                        uses += Triple(f, n.path, t)
                    }
                    is NodeVarDecl -> declared += n.name
                    is NodeDestructure -> declared += n.names
                    is NodeNamespace -> declared += n.name
                    is NodeFunction -> n.paramName?.let { declared += it }
                }
                children(n).asReversed().forEach { stack.addLast(it) }
            }
            f++
        }
        return ProgramAst(files, nodes, index, useTarget, uses, declared)
    }

    // ---- リンク（表 K と A を作って、生成クラスの静的フィールドに入れる）----

    /** runtimeNames は、新しい CakeRuntime のルートスコープの名前（コンパイル時と同じものになる） */
    /** 戻り値は、ランタイムの表 cakeGlobals の大きさ（runMain に渡す）*/
    fun link(p: ProgramAst, entry: ProgramClasses, runtimeNames: Set<String>): Int {
        val res = CakeResolver(runtimeNames - p.declared).resolve(p)
        val a = arrayOfNulls<Any>(p.nodes.size)
        for ((i, n) in p.nodes.withIndex()) {
            if (n is NodeRecordType) RecordClasses.preset[n.fields] = { t, vs, ctor, args -> entry.newRecord(i, t, vs.toTypedArray(), ctor, args.toTypedArray()) }
            a[i] = when (n) {
                is NodeFunction -> res.fnOf[n]?.takeIf { it.fast }?.let { fs ->
                    FastFnInfo(n.paramName, n.paramType, selfChainOf(n), fs.ownFrame, fs.scopeReturn, fs.token)
                } ?: ClosureInfo(n.paramName, UnitRef { entry.unit(i) }, selfChainOf(n), n.paramType)
                is NodeVar -> BuiltinRef(n.name)
                is NodeNamespace ->
                    NodeNamespace(n.name, CompiledNode(UnitRef { entry.unit(i) })).also { it.pos = n.pos }
                is NodeRecordType -> if (n.body == null && n.parent == null) null else
                    NodeRecordType(n.fields, CompiledNode(if (n.body == null) UnitRef { CompiledUnit { Unit } } else UnitRef { entry.unit(i) }),
                        n.impls, n.implArgs, n.parent?.compiled()).also { it.pos = n.pos; it.boxes = n.boxes; it.operators = n.operators }
                is NodeEnum -> n.compiled { r -> // バリアントと共通のメンバーの本体は、コンパイル済みのものにする
                    if (r.body == null && n.base == null) r
                    else NodeRecordType(r.fields, CompiledNode(if (r.body == null) UnitRef { CompiledUnit { Unit } } else UnitRef { entry.unit(p.index[r]!!) }), r.impls, r.implArgs).also { it.pos = r.pos; it.boxes = r.boxes; it.operators = r.operators }
                }
                is NodeTrait ->
                    NodeTrait(n.abstracts, CompiledNode(UnitRef { entry.unit(i) }), n.defaultNames, n.typeParams).also { it.operators = n.operators; it.box = n.box }.also { it.pos = n.pos }
                is NodeUse -> {
                    val t = p.useTarget[n]!!
                    UseInfo(t, UnitRef { entry.fileUnit(t) }, p.files[t].display.takeIf { it.startsWith("<PRELUDE ") })
                }
                else -> slotChildren(n)?.let { cs ->
                    val slots = List(cs.size) { ValueSlot() }
                    SlotInfo(slots, rebuild(n, slots))
                }
            }
        }
        entry.install(p.nodes.toTypedArray<Any?>(), a)
        return res.globalCount
    }

    fun runMain(entry: ProgramClasses, rt: CakeRuntime, globalCount: Int): Any {
        rt.cakeGlobals = arrayOfNulls(globalCount)
        CakeRT.markLoaded(rt, 0)
        return entry.fileUnit(0).eval(rt)
    }
}

// ============================================================
// jar の起動クラス（Main-Class）
// ============================================================

object CakeLauncher {
    /** 生成した入口のクラスの main から呼ばれる（jar の Main-Class は入口のクラス）*/
    @JvmStatic
    fun start(entry: ProgramClasses, args: Array<String>) {
        try {
            val program = CakeLinker.collect(ResourceSourceSet.load(entry.javaClass.classLoader, entry.javaClass.name))
            val rt = CakeRuntime(File("."))
            val globals = CakeLinker.link(program, entry, rt.scope.localNames().toSet())
            CakeLinker.runMain(entry, rt, globals)
        } catch (e: RuntimeException) {
            System.err.println("エラー: ${e.message}")
            exitProcess(1)
        }
    }
}


// ============================================================
// JVM の変数を使う関数
// ============================================================

/** クロージャに捕まえられる変数の箱。t は var の型（代入の検査用） */
class Cell(@JvmField var v: Any?, @JvmField var t: CakeType?)

/** 別のメソッドから、外側の関数へ抜ける return */
class CompiledReturn(val token: Any, val value: Any) :
    RuntimeException("return の戻り先の関数が見つかりません", null, false, false)

class FastFnInfo(
    val param: String?,
    val paramType: TypeExpr?,
    val selfChain: Int,
    val ownFrame: Boolean,     // 名前で引く変数があるので、呼び出しごとに Scope を作る
    val scopeReturn: Boolean,  // 解釈実行の return を受け止める
    val token: Boolean,        // 別のメソッドからの return（CompiledReturn）を受け止める
) {
    fun paramTypeFor(rt: CakeRuntime, scope: Scope): CakeType? {
        val te = paramType ?: return null
        val saved = rt.scope
        rt.scope = scope
        try {
            return TypeCache.erase(te, rt)
        } finally {
            rt.scope = saved
        }
    }
}

/** JVM の変数を使う関数の親。生成するクラスは body を実装する */
abstract class FastFn(
    @JvmField val rt: CakeRuntime,
    @JvmField val scope: Scope,
    @JvmField val env: Array<Any?>,
    @JvmField val info: FastFnInfo,
    private val ptype: CakeType?,
) : CakeFunction, SelfChained, TailCapable {

    override val selfChain: Int get() = info.selfChain


    /** 末尾呼び出しの結果（TailCall）も、ここで実行しきる */
    override fun run(arg: Any): Any = org.crpth.cake.func.trampoline(runTail(arg))

    override fun runTail(arg: Any): Any {
        val a = if (ptype == null) arg else ptype.coerce(arg) ?: throw RuntimeException(
            "型が合いません: 引数 ${info.param ?: "it"} は ${ptype.label} ですが ${typeOf(arg).label} が渡されました"
        )
        val frame = if (info.ownFrame) Scope(scope).also {
            it.returnable = info.scopeReturn
            it.running = true
        } else scope
        val tok: Any? = if (info.token) Any() else null
        try {
            return body(a, frame, tok)
        } catch (e: CompiledReturn) {
            if (tok != null && e.token === tok) return e.value
            throw e
        } catch (e: ReturnSignal) {
            if (info.scopeReturn && e.target === frame) return e.value
            throw e
        } finally {
            if (info.ownFrame) frame.running = false
        }
    }

    abstract fun body(arg: Any, frame: Scope, tok: Any?): Any
}

/** 組み込みの型の名前だけでできた型注釈は、ランタイムごとに1回だけ消去する */
object TypeCache {
    private val builtinNames = setOf("Int", "Double", "String", "Bool", "Unit", "Seq", "Dyn", "Maybe", "Function", "Long", "Float", "Short", "Byte", "Char")
    private val cache = java.util.IdentityHashMap<TypeExpr, Pair<CakeRuntime, CakeType>>()

    private fun simple(t: TypeExpr): Boolean = when (t) {
        is TypeExpr.Name -> t.isParam || (t.path.size == 1 && t.path[0] in builtinNames && t.args.all(::simple))
        is TypeExpr.Fn -> simple(t.param) && simple(t.result)
        is TypeExpr.JClass -> true
    }

    fun erase(t: TypeExpr, rt: CakeRuntime): CakeType {
        if (!simple(t)) return t.erase(rt)
        synchronized(cache) { cache[t]?.let { (r, ty) -> if (r === rt) return ty } }
        val ty = t.erase(rt)
        synchronized(cache) { cache[t] = rt to ty }
        return ty
    }
}

// ============================================================
// 変数の解決（コンパイル時とリンク時に同じ結果になる）
//
// 関数（FAST）の中で宣言した変数は JVM の変数にする:
//   LOCAL  … その関数のメソッドのローカル変数
//   CELL   … 内側の関数に捕まえられるので Cell に入れ、env で渡す
//   SCOPE  … 解釈実行のコードや型の名前から名前で引かれるので、Scope に置く
// Self は namespace / 型の本体の始めに1回だけ引いて（VALUE）、中の関数へ env で渡す。
// use か namespace を含む関数は、関数ごとスコープ方式（LEGACY）にする。
// ============================================================

enum class Storage { LOCAL, CELL, SCOPE, VALUE, GLOBAL }
// GLOBAL の var … 表には Scope の Variable そのものを入れる（名前での読み書きと同じ箱を共有する）
// GLOBAL … 1回だけ実行される領域（ファイルの直下、そこで定義した namespace / 型の本体）の let。
//          名前でも Scope に置くが、ランタイムの表 cakeGlobals の決まった番号にも入れ、そこから直接読む。

class FnScope(val node: NodeFunction?, val kind: Kind) {
    enum class Kind { FAST, LEGACY, REGION }
    val captures = LinkedHashSet<Any>()   // VarInfo か TokenOf
    var ownFrame = false
    var scopeReturn = false
    var token = false
    /** 1回だけ実行される領域（ファイルの直下、そこで定義した namespace / 型の本体）を JVM の変数方式で動かす */
    var jvm = false
    val fast: Boolean get() = kind == Kind.FAST || jvm
}

data class TokenOf(val fn: FnScope)

class InlineInfo {
    var needsFrame = false
}

class VarInfo(val name: String, val owner: FnScope, val mutable: Boolean, val inline: InlineInfo?) {
    var storage = Storage.LOCAL
    var used = false
    var globalIndex = -1
    override fun toString() = name
}

enum class RetKind { DIRECT, TOKEN, SCOPE, INTERP }
class RetInfo(val kind: RetKind, val target: FnScope?)

/** match の1つの枝: パターンが受け取る変数と、名前のスコープが要るか */
class ArmVars(val vars: Map<String, VarInfo>, val info: InlineInfo)

class Resolution {
    val fnOf = IdentityHashMap<NodeFunction, FnScope>()              // インライン化しない関数リテラル
    val inlined = IdentityHashMap<NodeFunction, InlineInfo>()        // インライン化するブロック
    val varRef = IdentityHashMap<INode, VarInfo>()                    // NodeVar / NodeAssign → 変数
    val declVar = IdentityHashMap<INode, VarInfo>()                   // NodeVarDecl → 変数
    val paramVar = IdentityHashMap<NodeFunction, VarInfo>()           // 引数（インライン化したブロックの it も）
    val blockVars = IdentityHashMap<NodeBlock, MutableList<VarInfo>>() // ブロックで宣言する変数
    val rets = IdentityHashMap<NodeReturn, RetInfo>()
    val regionOf = IdentityHashMap<INode, FnScope>()                  // ファイル / namespace / 型の本体
    val selfVar = IdentityHashMap<FnScope, VarInfo>()
    val memberGlobal = IdentityHashMap<INode, VarInfo>()               // Name.x → namespace のメンバー（GLOBAL）
    /** オーバーロードされた名前への呼び出し */
    val overloadCall: MutableSet<NodeCall> = java.util.Collections.newSetFromMap(IdentityHashMap())
    /** 丸ごと解釈実行するノード（_ の部分適用、オーバーロード、分割代入の引数を持つ関数など）*/
    val interp: MutableSet<INode> = java.util.Collections.newSetFromMap(IdentityHashMap())
    /** v ~ match { … } をコンパイルするもの: 枝ごとの、パターンが受け取る変数 */
    val matchVars = IdentityHashMap<NodeCall, List<ArmVars>>()
    var globalCount = 0

    /** 関数の env の並び（名前で引くことになった変数は除く）*/
    fun envOf(f: FnScope): List<Any> = f.captures.filter { it !is VarInfo || it.storage != Storage.SCOPE }
}

class CakeResolver(private val builtins: Set<String>) {
    private val res = Resolution()

    private class Lex(val parent: Lex?, val fn: FnScope, val boundary: Boolean, val inline: InlineInfo?) {
        val names = HashMap<String, Pair<VarInfo, Int>>() // 変数と、宣言した文の番号
        var cursor = Int.MAX_VALUE                          // 今たどっている文の番号
        var once = false                                    // 1回だけ実行される領域
        var nsMembers: MutableMap<String, VarInfo>? = null  // この領域が namespace の本体なら、メンバーの表
        val namespaces = HashMap<String, MutableMap<String, VarInfo>>() // ここで定義した namespace / 型の名前 → メンバー
    }

    /** let f<型>: … で宣言されたことのある名前（呼び出しは名前で引いて型で選ぶ） */
    private val overloaded = HashSet<String>()

    /** サブタイプが impl let で書いた名前。T.m を番号で直接読まずに、値の型から引く */
    private val overridden = HashSet<String>()

    /** <- U[式, …] */
    private fun parent(n: NodeRecordType, l: Lex) = n.parent?.let { walkInterp(it.type, l); walk(it.fn, l) }

    fun resolve(p: ProgramAst): Resolution {
        fun scan(n: INode) {
            if (n is NodeVarDecl && n.typeArgs.isNotEmpty()) overloaded += n.name
            val subs = if (n is NodeRecordType && n.parent != null) listOf(n) else if (n is NodeEnum && n.base != null) n.variants.map { it.second } else emptyList()
            for (s in subs) for (c in (s.body as? NodeBlock)?.children.orEmpty())
                for (d in if (c is NodeImpl) c.body.children else listOf(c)) if (d is NodeVarDecl && d.impl) overridden += d.name
            CakeLinker.children(n).forEach(::scan)
        }
        p.files.forEach { scan(it.ast) }
        for (f in p.files) region(f.ast, null, false, true, null)
        return res
    }

    /** 丸ごと解釈実行する呼び出し: _ による部分適用と、オーバーロードされた関数の呼び出し */
    /** オーバーロードされた名前への呼び出し（型引数なし）*/
    private fun overloadTarget(n: NodeCall): Boolean =
        (n.target as? NodeVar)?.let { it.typeArgs == null && !it.findRoot && it.name in overloaded } == true

    /** 丸ごと解釈実行する呼び出し: オーバーロードされた関数の _ による部分適用 */
    private fun interpCall(n: NodeCall): Boolean =
        overloadTarget(n) && n.args.any { it is NodeVar && it.isUnderscore() }

    private fun interpret(n: INode, l: Lex) {
        res.interp += n
        walkInterp(n, l)
    }

    private fun legacy(fn: NodeFunction): Boolean = fn.block.children.any(::hasUseOrNs)

    private fun hasUseOrNs(n: INode): Boolean = when (n) {
        is NodeUse, is NodeNamespace -> true
        is NodeFunction -> n.paramName == null && CakeLinker.children(n).any(::hasUseOrNs)
        else -> CakeLinker.children(n).any(::hasUseOrNs)
    }

    /** once: 1回だけ実行される領域。nsName: namespace / 型の本体なら、その名前（親の領域でメンバーの表を引くため）*/
    private fun region(body: INode, parent: Lex?, withSelf: Boolean, once: Boolean, nsName: String?, byName: List<String> = emptyList()) {
        val fs = FnScope(null, FnScope.Kind.REGION)
        fs.jvm = once // 1回だけ実行される領域の中（インライン化したブロックの変数など）は JVM の変数にする
        res.regionOf[body] = fs
        val l = Lex(parent, fs, true, null)
        l.once = once
        if (once && nsName != null && parent != null) l.nsMembers = parent.namespaces.getOrPut(nsName) { HashMap() }
        if (withSelf) {
            val v = VarInfo("Self", fs, false, null)
            v.storage = Storage.VALUE
            l.names["Self"] = v to -1
            res.selfVar[fs] = v
        }
        for (n in byName) l.names[n] = VarInfo(n, fs, false, null).also { it.storage = Storage.SCOPE } to -1 // 実行時に namespace に置く名前
        if (body is NodeBlock) walkBlock(body, l) else walk(body, l)
    }

    /** enum: バリアントと共通のメンバーの本体。name … let で付けた名前 */
    private fun enumNode(n: NodeEnum, l: Lex, name: String?) {
        val once = name != null && onceHere(l)
        for ((_, v) in n.variants) {
            v.fields.forEach { walkInterp(it.second, l) }
            v.impls.forEach { walkInterp(it.first, l) }
            v.body?.let { region(it, l, true, once, null) }
        }
        n.abstracts.forEach { typeNames(it.type, l) }
        n.base?.body?.let { region(it, l, true, once, name, n.abstracts.map { a -> a.name }) }
    }

    private fun walkBlock(b: NodeBlock, l: Lex) {
        if (l.fn.kind == FnScope.Kind.REGION && l.once) {
            // 1回だけ実行される領域の let は、番号を振って直接読めるようにする
            b.children.forEachIndexed { i, c ->
                if (c is NodeVarDecl && c.typeArgs.isEmpty() && !res.declVar.containsKey(c)) {
                    val v = VarInfo(c.name, l.fn, c.mutable, null)
                    v.storage = Storage.GLOBAL
                    v.globalIndex = res.globalCount++
                    l.names.putIfAbsent(c.name, v to i)
                    if (!c.mutable) l.nsMembers?.putIfAbsent(c.name, v) // Name.x で直接読むのは let だけ
                    res.declVar[c] = v
                } else if (c is NodeVarDecl && !res.declVar.containsKey(c)) {
                    // オーバーロードの候補: 値を番号の表にも入れる（静的に選ばれた呼び出しが直接読む）。名前は名前で引く
                    val v = VarInfo(c.name, l.fn, false, null)
                    v.storage = Storage.GLOBAL
                    v.globalIndex = res.globalCount++
                    res.declVar[c] = v
                }
            }
        }
        if (l.fn.fast) {
            val list = res.blockVars.getOrPut(b) { ArrayList() }
            b.children.forEachIndexed { i, c ->
                if (c is NodeVarDecl && c.typeArgs.isEmpty() && !res.declVar.containsKey(c)) {
                    val v = VarInfo(c.name, l.fn, c.mutable, l.inline)
                    l.names.putIfAbsent(c.name, v to i)
                    res.declVar[c] = v
                    list += v
                }
            }
        }
        b.children.forEachIndexed { i, c ->
            l.cursor = i
            walk(c, l)
        }
        l.cursor = Int.MAX_VALUE
    }

    private fun walk(n: INode, l: Lex) {
        when (n) {
            is NodeConst, is NodeUse -> {}
            is NodeBlock -> walkBlock(n, l)
            is NodeVar -> when {
                n.findRoot -> n.typeArgs?.forEach { walkInterp(it, l) } // name! はルートのスコープを名前で引く
                n.typeArgs != null -> { lookup(n.name, l, true); n.typeArgs.forEach { walkInterp(it, l) } }
                else -> lookup(n.name, l, false)?.let { res.varRef[n] = it }
            }
            is NodeQuestion -> { walk(n.left, l); walk(n.right, l) }
            is NodeVarDecl -> {
                if (n.typeArgs.isNotEmpty()) {
                    // オーバーロード（let f<Int>: …）: 値はコンパイルし、型引数を付けて名前で置く
                    n.typeArgs.forEach { walkInterp(it, l) }
                    n.typeAnn?.let { typeNames(it, l) }
                    walk(n.init, l)
                    if (l.fn.fast) {
                        val v = VarInfo(n.name, l.fn, n.mutable, l.inline)
                        v.storage = Storage.SCOPE
                        markFrame(v)
                        l.names[n.name] = v to l.cursor
                    }
                    return
                }
                val init = n.init
                if (init is NodeRecordType) {
                    // let A: [...] { 本体 }: 本体は A の namespace
                    init.fields.forEach { walkInterp(it.second, l) }
                    init.impls.forEach { walkInterp(it.first, l) }
                    parent(init, l)
                    init.body?.let { region(it, l, true, onceHere(l), n.name) }
                } else if (init is NodeTrait) {
                    // let T: trait { 本体 }: 既定の実装は T の namespace
                    init.abstracts.forEach { typeNames(it.second, l) }
                    region(init.body, l, true, onceHere(l), n.name)
                } else if (init is NodeEnum) {
                    enumNode(init, l, n.name)
                } else {
                    walk(init, l)
                }
                n.typeAnn?.let { typeNames(it, l) }
                if (l.fn.fast && !res.declVar.containsKey(n)) {
                    // ブロックの直下でない宣言は、名前で置く
                    val v = VarInfo(n.name, l.fn, n.mutable, l.inline)
                    v.storage = Storage.SCOPE
                    markFrame(v)
                    l.names[n.name] = v to l.cursor
                    res.declVar[n] = v
                }
            }
            is NodeAssign -> {
                walk(n.valueNode, l)
                lookup(n.name, l, false)?.let { res.varRef[n] = it }
            }
            is NodeFunction -> fn(n, l)
            is NodeCall -> call(n, l)
            is NodeReturn -> {
                n.value?.let { walk(it, l) }
                ret(n, l, false)
            }
            is NodeDestructure -> {
                walk(n.init, l)
                if (l.fn.fast) {
                    for (nm in n.names) for (x in setOf(nm, nm.removePrefix("_"))) {
                        if (x.isEmpty() || x == "_") continue
                        val v = VarInfo(x, l.fn, n.mutable, l.inline)
                        v.storage = Storage.SCOPE
                        markFrame(v)
                        l.names[x] = v to l.cursor
                    }
                }
            }
            is NodeMatch -> walk(n.lambda, l) // 値として使う match: { $m | $m ~ match { … } }
            is NodePatternDecl -> {
                walk(n.init, l)
                prefixes(n.pattern).forEach { walkInterp(it, l) }
                if (l.fn.fast) {
                    for (x in n.pattern.names()) {
                        val v = VarInfo(x, l.fn, false, l.inline)
                        v.storage = Storage.SCOPE
                        markFrame(v)
                        l.names[x] = v to l.cursor
                    }
                }
            }
            is NodeNamespace -> region(n.body, l, true, onceHere(l), n.name)
            is NodeRecordType -> {
                n.fields.forEach { walkInterp(it.second, l) }
                n.impls.forEach { walkInterp(it.first, l) }
                parent(n, l)
                n.body?.let { region(it, l, true, false, null) }
            }
            is NodeTrait -> {
                n.abstracts.forEach { typeNames(it.second, l) }
                region(n.body, l, true, false, null)
            }
            is NodeEnum -> enumNode(n, l, null)
            is NodeImpl -> {
                // @Trait { impl let … }: 宣言は型の namespace にそのまま入る（囲んでいる本体の続き）
                walk(n.trait, l)
                walkBlock(n.body, l)
            }
            is NodeTypeExpr -> typeNames(n.type, l)
            is NodeClassRef -> n.paramNodes?.forEach { walkInterp(it, l) }
            is NodeLogic -> { walk(n.left, l); walk(n.right, l) }
            is NodeCopy -> { n.type?.let { walk(it, l) }; n.fields.forEach { walk(it.second, l) } }
            is NodeNestedCopy -> walk(n.copy, l)
            is AbsNodeBinaryOp -> { walk(n.left, l); walk(n.right, l) }
            else -> {
                val cs = CakeLinker.slotChildren(n)
                if (cs == null) {
                    walkInterp(n, l) // 解釈実行するノード
                    return
                }
                cs.forEach { walk(it, l) }
                // Name.x: 1回だけ実行される namespace のメンバーなら、番号で直接読む
                if (n is NodeMember && n.typeArgNodes == null && n.name !in overridden) {
                    val t = n.target
                    if (t is NodeVar) lookupNs(t.name, l)?.get(n.name)?.let { res.memberGlobal[n] = it }
                }
                when (n) {
                    is NodeMember -> n.typeArgNodes?.forEach { walkInterp(it, l) }
                    is NodeDollar -> n.typeArgNodes?.forEach { walkInterp(it, l) }
                }
            }
        }
    }

    /** 解釈実行される部分: 触れる変数は名前で引けるようにする */
    private fun walkInterp(n: INode, l: Lex) {
        when (n) {
            is NodeAssign -> { lookup(n.name, l, true); walkInterp(n.valueNode, l) }
            is NodeReturn -> { n.value?.let { walkInterp(it, l) }; ret(n, l, true) }
            is NodeTypeExpr -> typeNames(n.type, l)
            is NodeVarDecl -> { n.typeAnn?.let { typeNames(it, l) }; n.typeArgs.forEach { walkInterp(it, l) }; walkInterp(n.init, l) }
            is NodeVar -> if (!n.findRoot) lookup(n.name, l, true) else {}
            is NodeFunction -> {
                n.paramType?.let { typeNames(it, l) }
                val inner = Lex(l, FnScope(n, FnScope.Kind.LEGACY), true, null)
                CakeLinker.children(n).forEach { walkInterp(it, inner) }
            }
            else -> CakeLinker.children(n).forEach { walkInterp(it, l) }
        }
    }

    private fun typeNames(t: TypeExpr, l: Lex) {
        when (t) {
            is TypeExpr.Name -> {
                if (!t.isParam) lookup(t.path[0], l, true)
                t.args.forEach { typeNames(it, l) }
            }
            is TypeExpr.Fn -> { typeNames(t.param, l); typeNames(t.result, l) }
            is TypeExpr.JClass -> {}
        }
    }

    private fun fn(n: NodeFunction, l: Lex) {
        if (n.isDestructuring) { interpret(n, l); return } // { (a, b) | … } は CakeClosure にする
        val fs = FnScope(n, if (legacy(n)) FnScope.Kind.LEGACY else FnScope.Kind.FAST)
        res.fnOf[n] = fs
        n.paramType?.let { typeNames(it, l) }
        val body = Lex(l, fs, true, null)
        if (fs.fast) {
            val v = VarInfo(n.paramName ?: "it", fs, false, null)
            body.names[v.name] = v to -1
            res.paramVar[n] = v
        }
        walkBlock(n.block, body)
    }

    private fun inlineBlock(fn: NodeFunction, l: Lex, name: String) {
        val info = InlineInfo()
        res.inlined[fn] = info
        fn.paramType?.let { typeNames(it, l) }
        val b = Lex(l, l.fn, false, info)
        if (l.fn.fast) {
            val v = VarInfo(name, l.fn, false, info)
            b.names[name] = v to -1
            res.paramVar[fn] = v
        }
        walkBlock(fn.block, b)
    }

    private fun call(n: NodeCall, l: Lex) {
        if (interpCall(n)) { interpret(n, l); return }
        val m = n.target as? NodeMatch
        if (m != null && n.args.size == 1) {
            if (!l.fn.fast) { interpret(n, l); return }
            // v ~ match { … }: 枝ごとに、パターンが受け取る名前と、ブロックの let を、その枝だけで見える変数にする
            walk(n.args[0], l)
            res.matchVars[n] = m.arms.map { (p, body, guard) ->
                val unused = unusedTypes(p)
                prefixes(p).forEach { if (it !in unused) walk(it, l) }
                val info = InlineInfo()
                val arm = Lex(l, l.fn, false, info)
                val mv = LinkedHashMap<String, VarInfo>()
                for (x in p.names()) {
                    val v = VarInfo(x, l.fn, false, info)
                    mv[x] = v
                    arm.names[x] = v to -1
                }
                guard?.let { walk(it, arm) }
                walk(body, arm)
                ArmVars(mv, info)
            }
            return
        }
        if (overloadTarget(n)) {
            // オーバーロードの呼び出し: 引数はコンパイルし、候補は静的に（決まらなければ実行時に名前で）選ぶ
            lookup((n.target as NodeVar).name, l, true)
            n.args.forEach { walk(it, l) }
            res.overloadCall += n
            return
        }
        if (n.args.any { it is NodeVar && it.isUnderscore() }) { // (_, b) ~ f: _ 以外の引数と f を計算しておく
            walk(n.target, l)
            n.args.forEach { if (!(it is NodeVar && it.isUnderscore())) walk(it, l) }
            return
        }
        CakeLinker.ifShape(n, builtins)?.let { s ->
            walk(s.cond, l)
            inlineBlock(s.thenFn, l, "it")
            s.elseFn?.let { inlineBlock(it, l, "it") }
            return
        }
        CakeLinker.forShape(n, builtins)?.let { (xs, fn) ->
            val r = if (CakeLinker.isRepeat(n, builtins)) null else CakeLinker.irangeShape(xs, builtins)
            if (r != null) { walk(r.first, l); walk(r.second, l) } else walk(xs, l)
            inlineBlock(fn, l, fn.paramName ?: "it")
            return
        }
        CakeLinker.loopShape(n, builtins)?.let { fn ->
            inlineBlock(fn, l, "it")
            return
        }
        walk(n.target, l)
        n.args.forEach { walk(it, l) }
    }

    /** l の直下（インライン化したブロックの中でない）が、1回だけ実行される領域か */
    private fun onceHere(l: Lex): Boolean = l.boundary && l.fn.kind == FnScope.Kind.REGION && l.once

    /** 名前 name が、1回だけ実行される namespace / 型を指すなら、そのメンバーの表 */
    private fun lookupNs(name: String, from: Lex): Map<String, VarInfo>? {
        var l: Lex? = from
        while (l != null) {
            l.namespaces[name]?.let { return it }
            val e = l.names[name]
            if (e != null && e.first.storage != Storage.GLOBAL) return null // ほかの変数に隠されている
            if (l.boundary && l.fn.kind == FnScope.Kind.LEGACY) return null
            l = l.parent
        }
        return null
    }

    private fun markFrame(v: VarInfo) {
        if (v.inline != null) v.inline.needsFrame = true else v.owner.ownFrame = true
    }

    private fun lookup(name: String, from: Lex, interpStart: Boolean): VarInfo? {
        var l: Lex? = from
        var interp = interpStart
        var crossedRegion = false
        var crossedFn = false
        val crossed = ArrayList<FnScope>()
        while (l != null) {
            val e = l.names[name]
            if (e != null && (crossedFn || e.second < l.cursor)) return found(e.first, interp, crossedRegion, crossed)
            if (l.boundary) {
                when (l.fn.kind) {
                    FnScope.Kind.FAST -> crossed += l.fn
                    FnScope.Kind.REGION -> crossedRegion = true
                    FnScope.Kind.LEGACY -> interp = true
                }
                crossedFn = true
            }
            l = l.parent
        }
        return null // ルート・組み込みなど、名前で引く
    }

    private fun found(v: VarInfo, interpIn: Boolean, crossedRegion: Boolean, crossed: List<FnScope>): VarInfo? {
        if (v.storage == Storage.SCOPE) return null
        if (v.storage == Storage.GLOBAL) return if (interpIn) null else v // どこからでも番号で読める
        // 領域の境界をまたいだ先の変数は、名前で引く（領域は名前のスコープで動くため）
        val interp = interpIn || crossedRegion
        if (v.storage == Storage.VALUE) {
            if (interp) return null
            v.used = true
            crossed.forEach { it.captures += v }
            return v
        }
        if (interp) {
            v.storage = Storage.SCOPE
            markFrame(v)
            return null
        }
        if (crossed.isNotEmpty()) {
            v.storage = Storage.CELL
            crossed.forEach { it.captures += v }
        }
        return v
    }

    private fun ret(n: NodeReturn, from: Lex, interp: Boolean) {
        var l: Lex? = from
        var method: FnScope? = null
        val crossed = ArrayList<FnScope>()
        var legacyCrossed = false
        var target: FnScope? = null
        while (l != null) {
            if (l.boundary) {
                val f = l.fn
                if (method == null) method = f
                if (f.kind == FnScope.Kind.REGION) break
                if (f.node?.paramName != null) { target = f; break }
                if (f.fast) crossed += f else legacyCrossed = true // 引数なしの { } は素通し
            }
            l = l.parent
        }
        val info = when {
            target == null -> RetInfo(RetKind.INTERP, null)
            interp -> {
                if (target.fast) { target.scopeReturn = true; target.ownFrame = true }
                RetInfo(RetKind.INTERP, target)
            }
            !target.fast -> RetInfo(if (method!!.fast) RetKind.SCOPE else RetKind.INTERP, target)
            method === target -> RetInfo(RetKind.DIRECT, target)
            legacyCrossed || !method!!.fast -> {
                target.scopeReturn = true
                target.ownFrame = true
                RetInfo(if (method!!.fast) RetKind.SCOPE else RetKind.INTERP, target)
            }
            else -> {
                target.token = true
                crossed.forEach { it.captures += TokenOf(target) }
                RetInfo(RetKind.TOKEN, target)
            }
        }
        if (!interp) res.rets[n] = info
    }
}
