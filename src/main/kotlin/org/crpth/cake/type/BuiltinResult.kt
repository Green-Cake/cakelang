package org.crpth.cake.type

import org.crpth.cake.CakeError
import org.crpth.cake.CakeObject
import org.crpth.cake.CakeParser
import org.crpth.cake.CakeRuntime
import org.crpth.cake.JavaThrown
import org.crpth.cake.StopSignal
import org.crpth.cake.Variable
import org.crpth.cake.compile.CakeRecord
import org.crpth.cake.compile.CompiledReturn
import org.crpth.cake.compile.RecordClasses
import org.crpth.cake.func
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.func.TailCall
import org.crpth.cake.node.INode
import org.crpth.cake.node.NodeEnum
import org.crpth.cake.node.NodeRecordType
import org.crpth.cake.node.NodeVarDecl
import org.crpth.cake.node.ReturnSignal

/**
 * 組み込みの enum Result:
 *
 *   let Result<T!>: enum {
 *       Value[value@T!]
 *       Error[error@java.lang.Exception]
 *   }
 *
 *   { 式 } ~ try                 … 式の値を Value に、起きた例外（panic と実行時エラーも）を Error に包む
 *   let f@A -> Result<B>: { … }  … 戻り値の型が Result の関数は、中で起きた例外を Error にして返す
 *   throws の付いた Java のメソッドとコンストラクタ … Result を返す（JavaArgs.throwing）
 *
 * 包む規則と ? は Maybe と同じ（Boxes）。
 */
object BuiltinResult {
    const val NAME = "Result"

    val node: NodeEnum = run {
        val decl = CakeParser("let $NAME<T!>: enum {\n    Value[value@T!]\n    Error[error@`java.lang.Exception`]\n}\n", "<builtin $NAME>").parse().children.single() as NodeVarDecl
        decl.init as NodeEnum
    }
    val valueNode: NodeRecordType get() = node.variants[0].second
    val errorNode: NodeRecordType get() = node.variants[1].second

    init {
        synchronized(RecordClasses) {
            RecordClasses.preset[valueNode.fields] = { t, vs, _, _ -> ResultValue(t, vs[0]) }
            RecordClasses.preset[errorNode.fields] = { t, vs, _, _ -> ResultError(t, vs[0]) }
        }
    }

    lateinit var current: CakeEnum
        private set

    fun value(v: Any): Any = ResultValue(current.variants["Value"]!!, v)
    fun error(e: Exception): Any = ResultError(current.variants["Error"]!!, e)

    /** block の値か、起きた例外を包む */
    inline fun attempt(block: () -> Any): Any = try {
        val v = block()
        if (v is CakeResult) v else value(v)
    } catch (e: Exception) {
        failure(e)
    }

    /**
     * 起きた例外を Error に包む。位置を付けるための CakeError などは外して、もとの例外にする。
     * return のための例外と、ブラウザーの「停止」、Java の Error（スタックあふれなど）は、受け止めずに投げ直す。
     */
    @JvmStatic fun failure(t: Throwable): Any {
        var e: Throwable = t
        while (true) {
            if (e is ReturnSignal || e is CompiledReturn || e is StopSignal) throw t
            e = if (e is CakeError || e is JavaThrown) e.cause ?: break else break
        }
        if (e is CakeError) e = RuntimeException(e.reason, e)
        // JVM は、同じ場所で何度も起きた例外のメッセージを省くことがある（ブラウザー用の JVM には、もともとない）
        if (e is ArithmeticException && e.message == null) e = ArithmeticException("/ by zero")
        return error(e as? Exception ?: throw t)
    }

    /** エラーメッセージにするときの、例外の説明 */
    fun describe(e: Any): String = if (e is Exception && e.javaClass == RuntimeException::class.java) e.message ?: "$e" else "$e"

    fun install(runtime: CakeRuntime) {
        val e = node.eval(runtime) as CakeEnum
        e.name = NAME
        current = e
        runtime.scope.declare(NAME, variable())
        Boxes.members(runtime, e)
    }

    fun variable() = Variable(false, CakeRuntime.typeOf(current), current)
}

/** 組み込みの Result の値 */
sealed interface CakeResult

class ResultValue(type: CakeTypeObject, @JvmField val f0: Any) : CakeRecord(type), CakeResult {
    override fun cakeField(i: Int): Any = if (i == 0) f0 else throw outOfRange(i)
}

class ResultError(type: CakeTypeObject, @JvmField val f0: Any) : CakeRecord(type), CakeResult {
    override fun cakeField(i: Int): Any = if (i == 0) f0 else throw outOfRange(i)
}

/** 戻り値の型が Result の関数の、結果を包む関数。末尾呼び出しの先で起きた例外も、これが付いていれば受け止める（trampoline）*/
class ResultGuard(private val box: (Any) -> Any) : (Any) -> Any {
    override fun invoke(v: Any): Any = box(v)
}

/**
 * Maybe と Result、trait Box（boxing.cake）を実装した型に共通の規則。
 *   包む … 型がこれらの場所に、中身の型の値を渡したとき（wrap）
 *   ?    … 値があれば取り出し、なければ右辺（unwrap）
 */
object Boxes {
    const val TRAIT = "Box"
    const val FILE = "boxing"

    /** 型が Box を実装しているか */
    fun isBox(t: CakeTypeObject): Boolean = t.ancestors().any { a -> a.initialize(); a.traits.any { it.source.box } }

    /** v が値を持っていればその値、持っていなければ null。包む型の値でなければ v */
    @JvmStatic fun unwrap(v: Any): Any? = when (v) {
        is MaybeValue -> v.f0
        is MaybeNull -> null
        is ResultValue -> v.f0
        is ResultError -> null
        is CakeObject -> if (!isBox(v.type)) v else when (val r = (v.type.traitMember("unwrap") as CakeFunction).run(v)) {
            is MaybeValue -> r.f0
            is MaybeNull -> null
            else -> r
        }
        else -> v
    }

    /** Box を実装した型 t（enum なら CakeEnum）の値に包む */
    fun wrap(t: CakeType, v: Any): Any {
        val o = (t as? CakeEnum)?.base ?: t as CakeTypeObject
        return (o.traitMember("wrap") as CakeFunction).run(v)
    }

    private fun get(v: Any): Any = when (v) {
        is MaybeValue -> v.f0
        is ResultValue -> v.f0
        is ResultError -> throw JavaThrown(BuiltinResult.describe(v.f0), v.f0 as Exception)
        else -> throw RuntimeException("値がありません: Maybe.Null")
    }

    private fun map(f: CakeFunction, v: Any): Any = when (v) {
        is MaybeValue -> f.run(v.f0).let { if (it is CakeMaybe) it else BuiltinMaybe.value(it) }
        is ResultValue -> BuiltinResult.attempt { f.run(v.f0) }
        else -> v
    }

    /** 組み込みの2つには、trait Box のメンバーを Kotlin で付ける（boxing.cake を読み込まなくても使える）*/
    fun members(runtime: CakeRuntime, e: CakeEnum) {
        val own = mapOf(
            "get" to func { get(it) },
            "unwrap" to func { BuiltinMaybe.of(unwrap(it)) },
            // f ~ r$map: 値があれば f を適用する（f の値が同じ型なら、二重には包まない）
            "map" to func { r -> func { f -> map(f as? CakeFunction ?: throw RuntimeException("map には関数を渡してください"), r) } },
        )
        for (t in e.variants.values) for ((name, f) in own) t.namespace(runtime).scope.declare(name, Variable(false, CakeRuntime.FunctionType, f))
    }

    /** 文の値として捨てた v が、失敗した Result なら警告する。無視するつもりなら ? unit と書く */
    @JvmStatic fun dropped(v: Any?, runtime: CakeRuntime, node: Any?) {
        val r = if (v is MaybeValue) v.f0 else v
        if (r is ResultError) runtime.warn("失敗した Result を使っていません: ${BuiltinResult.describe(r.f0)}（無視してよいなら ? unit を付けてください）", (node as INode?)?.pos)
    }

    // ---- コンパイルしたコードから: kind は包み方 ----
    //   M … Maybe、R … Result、U<番号>: … Box を実装した型（番号は定義のノード）。続けて、中身の包み方か #数の型

    private val boxers = java.util.concurrent.ConcurrentHashMap<String, (Any) -> Any>()

    /** 末尾呼び出しなら、その結果を包む */
    fun box(v: Any, kind: String): Any {
        if (v is CakeMaybe && kind[0] == 'M' || v is CakeResult && kind[0] == 'R') return v
        val f = boxers.getOrPut(kind) { boxer(kind) { error("U") } }
        return if (v is TailCall) attach(v, f) else f(v)
    }

    fun boxUser(v: Any, kind: String, typeOf: (Int) -> CakeType): Any {
        val f = boxer(kind, typeOf)
        return if (v is TailCall) attach(v, f) else f(v)
    }

    /** 末尾呼び出しの結果を包む関数を足す（先に付いているものを先に適用する）*/
    fun attach(v: TailCall, f: (Any) -> Any): TailCall {
        val g = v.box
        if (g == null || g === f) v.box = f
        else {
            val both = { x: Any -> f(g(x)) }
            v.box = if (f is ResultGuard || g is ResultGuard) ResultGuard(both) else both
        }
        return v
    }

    private fun boxer(kind: String, typeOf: (Int) -> CakeType): (Any) -> Any {
        if (kind.isEmpty()) return { it }
        val c = kind[0]
        if (c == '#') { val k = org.crpth.cake.compile.ST.classOfName(kind.drop(1))!!; return { x -> widen(x, k) ?: x } }
        if (c == 'U') {
            val inner = boxer(kind.substringAfter(':'), typeOf)
            val t = typeOf(kind.substring(1, kind.indexOf(':')).toInt())
            return { x -> if (t.coerce(x) != null) x else wrap(t, inner(x)) }
        }
        val inner = boxer(kind.drop(1), typeOf)
        return if (c == 'M') { x -> if (x is CakeMaybe) x else BuiltinMaybe.value(inner(x)) }
        else ResultGuard { x -> if (x is CakeResult) x else BuiltinResult.value(inner(x)) }
    }
}
