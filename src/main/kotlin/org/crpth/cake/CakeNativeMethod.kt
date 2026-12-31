package org.crpth.cake

import org.crpth.cake.func.CakeFunction
import org.crpth.cake.node.ReturnSignal
import org.crpth.cake.type.BuiltinResult
import org.crpth.cake.type.CakeType
import org.crpth.cake.type.boxed
import org.crpth.cake.type.canWiden
import org.crpth.cake.type.toJavaArg
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier

// ============================================================
// CakeNativeMethod — Java / Kotlin のメソッドを CakeFunction として呼ぶ
//
//   (args..., receiver) ~ T.method    … レシーバは最後（self を最後に取る関数と同じ向き）
//   (args...) ~ T.staticMethod        … static メソッドはレシーバなし
//   receiver$method                   … レシーバを先に決めて、引数を後から渡す（bind）
//
// (a, b) ~ T.m や (a, b) ~ obj$m のように引数をまとめて渡したときは、引数の数がその数のメソッドを選ぶ（applyAll）。
//   ("ff", 16) ~ Integer.parseInt は parseInt(String, int)。parseInt(String) があっても先に呼ばない
// その数のメソッドがないときと、引数を1つずつ渡したときは、届くたびに次の順で決める。最短で呼べるものを優先する。
//   1. static で、引数の数と型が合うメソッドがあれば、呼ぶ
//   2. 届いた値がレシーバ（owner のインスタンス）で、それまでの引数に合う
//      インスタンスメソッドがあれば、その値をレシーバにして呼ぶ
//   3. まだ続きがありうるなら、続きを待つ関数を返す
//   引数なしの static は、unit を1つ渡して呼ぶ（unit ~ Math.random）
// 型を指定する（T.method<型, ...>）ときは、引数の数が決まるので、曖昧さはない。
//
// 引数の型の合わせ方は、次の順に試す（JavaArgs）。
//   1. そのまま渡せる  2. 数を広げる（Int → long / double など）  3. Double を float にする
// ============================================================

/** 引数をまとめて受け取り、その数で呼ぶメソッドを決める関数 */
interface MultiArg : CakeFunction {
    fun applyAll(args: List<Any>): Any
}

/** 呼ぶ関数 f に引数を順に渡す。Java のメソッドには、まとめて渡す */
fun applyAll(f: Any, args: List<Any>): Any {
    if (f is MultiArg) return f.applyAll(args)
    var cur = f
    for ((i, a) in args.withIndex()) {
        cur = (cur as? CakeFunction ?: throw RuntimeException("${i + 1}個目の引数の適用先が関数ではありません: $cur")).run(a)
    }
    return cur
}

/** Java のメソッドの引数の型の合わせ方（インタプリタと型検査器で共通）*/
object JavaArgs {
    /** 段階: 0 … そのまま渡せる、1 … 数を広げる、2 … Double を float にする */
    val levels = 0..2

    /** 型 from の値を、引数の型 to に、level までの変換で渡せるか */
    fun accepts(to: Class<*>, from: Class<*>, level: Int): Boolean =
        to.boxed().isAssignableFrom(from.boxed()) || JavaFunctions.accepts(to, from) ||
            (level >= 1 && canWiden(from, to)) ||
            (level >= 2 && from.boxed() == Double::class.javaObjectType && to.boxed() == Float::class.javaObjectType)

    private fun sub(a: Class<*>, b: Class<*>) = b.boxed().isAssignableFrom(a.boxed()) || canWiden(a, b) || JavaFunctions.prefers(a, b)

    /** a の引数の型が、どれも b の引数の型と同じか、より具体的か */
    fun moreSpecific(a: Array<Class<*>>, b: Array<Class<*>>) = a.indices.all { sub(a[it], b[it]) }

    /**
     * 当てはまるもの ms のうち、最も具体的なもの。関数を渡す先の interface が違うだけで決まらなければ、エラーにする
     * （そのほかの決まらないものは、先に見つけたもの）
     */
    fun <T : java.lang.reflect.Executable> best(ms: List<T>, args: List<Any>): T? {
        fun better(a: T, b: T) = moreSpecific(a.parameterTypes, b.parameterTypes)
        val r = ms.reduceOrNull { a, b -> if (better(b, a) && !better(a, b)) b else a } ?: return null
        ms.firstOrNull { m -> !better(r, m) && args.indices.any { i -> m.parameterTypes[i] != r.parameterTypes[i] && listOf(m, r).any { JavaFunctions.convertsOnly(args[i], it.parameterTypes[i]) } } }?.let { m ->
            fun show(e: T) = e.parameterTypes.joinToString(", ") { it.simpleName }
            throw RuntimeException("${r.declaringClass.simpleName} の ${if (r is Method) r.name else "コンストラクタ"} は、(${show(r)}) と (${show(m)}) のどちらにも渡せます。関数を { … } ~ 型 の形で渡してください")
        }
        return r
    }

    /**
     * 公開されていないクラス（や、モジュールが外に出していないパッケージのクラス）の public メソッドは直接呼べないので、
     * 呼べる親クラス・インターフェースの、同じシグネチャのメソッドに置き換える（SunGraphics2D → Graphics2D など）。
     */
    fun accessible(m: Method, owner: Class<*>): Method {
        if (open(m.declaringClass)) return m
        val seen = HashSet<Class<*>>()
        fun search(k: Class<*>?): Method? {
            if (k == null || !seen.add(k)) return null
            if (open(k)) try { return k.getMethod(m.name, *m.parameterTypes) } catch (_: NoSuchMethodException) {}
            k.interfaces.forEach { i -> search(i)?.let { return it } }
            return search(k.superclass)
        }
        return search(owner) ?: m
    }

    private val throwing = java.util.concurrent.ConcurrentHashMap<java.lang.reflect.Executable, Boolean>()

    /**
     * throws の付いたメソッドかコンストラクタか（値は Result になる）。
     * 親クラスのメソッドに付いていれば、上書きして throws を外したものも同じに扱う
     * （インタプリタは値の実際のクラス、型検査は静的な型から調べるので、答えが変わらないように）
     */
    fun throwing(e: java.lang.reflect.Executable): Boolean = throwing.getOrPut(e) {
        if (e.exceptionTypes.isNotEmpty()) return@getOrPut true
        if (e !is Method || Modifier.isStatic(e.modifiers)) return@getOrPut false
        // cake$super0$close … super$close
        val name = if (e.name.startsWith("cake\$super")) e.name.substringAfter("super").substringAfter('$') else e.name
        generateSequence(e.declaringClass.superclass) { it.superclass }.takeWhile { it != Any::class.java }.any { c -> // clone などは、Object のものを見ない
            try { c.getDeclaredMethod(name, *e.parameterTypes).exceptionTypes.isNotEmpty() } catch (_: NoSuchMethodException) { false }
        }
    }

    private fun open(c: Class<*>) = Modifier.isPublic(c.modifiers) && c.module.isExported(c.packageName)
}

/** obj$m（まだ引数を渡していないもの）。引数をまとめて渡せば、その数のメソッドを選ぶ */
class BoundNative(private val method: CakeNativeMethod, private val receiver: Any) : MultiArg {
    override fun applyAll(args: List<Any>): Any = method.applyBound(receiver, args)
    override fun run(arg: Any): Any = applyAll(listOf(arg))
}

class CakeNativeMethod(
    private val owner: Class<*>,
    private val name: String,
    private val paramTypes: List<CakeType>?   // <...> で型を指定したとき。null なら引数から推論
) : MultiArg {

    // 名前が一致する public メソッド（static も含む）。本物を先に、bridge を後ろに
    private val candidates: List<Method> = owner.methods
        .filter { it.name == name }
        .sortedBy { it.isBridge }
        .map { JavaArgs.accessible(it, owner) }
        .distinctBy { Pair(isStatic(it), it.parameterTypes.toList()) }

    init {
        if (candidates.isEmpty())
            throw RuntimeException("${owner.simpleName} に '$name' というメソッドがありません")
    }

    // <...> 指定時は、その型に完全一致するメソッドをここで解決する
    private val explicit: Method? = paramTypes?.let { pts ->
        val wanted = pts.map { it.clazz.boxed() }
        candidates.firstOrNull { m ->
            val ps = m.parameterTypes
            ps.size == wanted.size && ps.indices.all { ps[it].boxed() == wanted[it] }
        } ?: throw RuntimeException(
            "${owner.simpleName} に $name(${pts.joinToString(", ") { it.label }}) というメソッドがありません"
        )
    }

    // ---------- 引数をまとめて渡す ----------

    /** (args…) ~ T.m: static なら引数の数、インスタンスメソッドなら引数 + レシーバの数が合うものを選ぶ */
    override fun applyAll(args: List<Any>): Any {
        if (explicit == null && args.size > 1) {
            pickStatic(args)?.let { return invoke(it, null, args) }
            if (owner.isInstance(args.last())) {
                pickInstance(args.dropLast(1))?.let { return invoke(it, args.last(), args.dropLast(1)) }
            }
        }
        var cur: Any = this
        for ((i, a) in args.withIndex()) {
            cur = (cur as? CakeFunction ?: throw RuntimeException("${i + 1}個目の引数の適用先が関数ではありません: $cur")).run(a)
        }
        return cur
    }

    /** (args…) ~ obj$m: 引数の数が合うものを選ぶ。なければ、引数なしのメソッドの結果に渡すか、続きを待つ */
    fun applyBound(receiver: Any, args: List<Any>): Any {
        if (explicit == null) pickInstance(args)?.let { return invoke(it, receiver, args) }
        return applyAll(bind(receiver), args)
    }

    // ---------- 引数を先に、レシーバを最後に ----------

    override fun run(arg: Any): Any = advance(emptyList(), arg)

    private fun advance(prev: List<Any>, a: Any): Any {
        explicit?.let { return advanceExplicit(it, prev, a) }

        val got = prev + a
        pickStatic(got)?.let { return invoke(it, null, got.take(it.parameterCount)) }
        if (owner.isInstance(a)) {
            pickInstance(prev)?.let { return invoke(it, a, prev) }
        }
        if (!canContinue(got)) throw RuntimeException(
            "${owner.simpleName}.$name に合うメソッドがありません（引数: ${got.joinToString(", ") { CakeRuntime.typeOf(it).label }}）"
        )
        return object : CakeFunction {
            override fun run(arg: Any): Any = advance(got, arg)
        }
    }

    // 型を指定したメソッド。static は引数 n 個、インスタンスは引数 n 個 + レシーバ
    private fun advanceExplicit(m: Method, prev: List<Any>, a: Any): Any {
        val n = m.parameterCount
        val static = isStatic(m)
        val needed = if (static) maxOf(n, 1) else n + 1 // 引数なしの static は、何か1つ渡されたら呼ぶ
        val v = if (prev.size < n) convert(prev.size, a) else a // 引数の位置なら、型に合わせて変換・検査
        val got = prev + v
        if (got.size < needed) return object : CakeFunction {
            override fun run(arg: Any): Any = advanceExplicit(m, got, arg)
        }
        if (static) return invoke(m, null, got.take(n))
        if (!owner.isInstance(v)) throw RuntimeException(
            "${owner.simpleName}.$name のレシーバは ${owner.simpleName} である必要があります（渡された値: ${CakeRuntime.typeOf(v).label}）"
        )
        return invoke(m, v, got.take(n))
    }

    // static で、引数の数と型が合うもの（なければ null）
    private fun pickStatic(got: List<Any>): Method? {
        if (got.size == 1 && got[0] === Unit) {
            candidates.firstOrNull { isStatic(it) && it.parameterCount == 0 }?.let { return it }
        }
        return pick(got) { isStatic(it) }
    }

    // インスタンスメソッドで、args を引数に取るもの（なければ null）
    private fun pickInstance(args: List<Any>): Method? = pick(args) { !isStatic(it) }

    /** 引数の数が合うもののうち、変換のいちばん少ない段階で当てはまるものから、最も具体的なもの */
    private fun pick(args: List<Any>, which: (Method) -> Boolean): Method? {
        val ms = candidates.filter { which(it) && it.parameterCount == args.size }
        for (level in JavaArgs.levels) JavaArgs.best(ms.filter { fits(it, args, level) }, args)?.let { return it }
        return null
    }

    // 引数がまだ増えるか、レシーバだけが足りないか
    private fun canContinue(got: List<Any>): Boolean = candidates.any { m ->
        val n = m.parameterCount
        (if (isStatic(m)) n > got.size else n >= got.size) && fits(m, got.take(n))
    }

    // ---------- レシーバを先に決めて、引数を後から（obj$name 用）----------

    // 引数がなければ、呼んだ結果の値を返す。あれば、続きを待つ関数を返す
    fun bind(receiver: Any): Any {
        if (!owner.isInstance(receiver)) throw RuntimeException(
            "${owner.simpleName}.$name のレシーバは ${owner.simpleName} である必要があります（渡された値: ${CakeRuntime.typeOf(receiver).label}）"
        )
        if (explicit != null && isStatic(explicit))
            throw RuntimeException("$name は static メソッドなので、obj\$$name とは書けません")
        return stepBound(receiver, emptyList())
    }

    private fun stepBound(receiver: Any, got: List<Any>): Any {
        val m: Method? =
            if (explicit != null) explicit.takeIf { it.parameterCount == got.size } else pickInstance(got)
        if (m != null) return invoke(m, receiver, got)

        val more = if (explicit != null) got.size < explicit.parameterCount
        else candidates.any { !isStatic(it) && it.parameterCount > got.size && fits(it, got) }
        if (!more) throw RuntimeException(
            "${owner.simpleName}.$name に合うメソッドがありません（引数: ${got.joinToString(", ") { CakeRuntime.typeOf(it).label }}）"
        )
        return object : CakeFunction {
            override fun run(arg: Any): Any {
                return stepBound(receiver, got + (if (explicit != null) convert(got.size, arg) else arg))
            }
        }
    }

    // ---------- 共通 ----------

    private fun isStatic(m: Method) = Modifier.isStatic(m.modifiers)

    private fun fits(m: Method, args: List<Any>, level: Int = JavaArgs.levels.last) =
        args.size <= m.parameterCount && args.indices.all { JavaArgs.accepts(m.parameterTypes[it], args[it].javaClass, level) }

    // <...> 指定時は、型に合わせて変換・検査する
    private fun convert(i: Int, a: Any): Any {
        val pts = paramTypes ?: return a
        return pts[i].coerce(a) ?: toJavaArg(a, pts[i].clazz) ?: throw RuntimeException(
            "型が合いません: ${owner.simpleName}.$name の${i + 1}番目の引数は ${pts[i].label} ですが ${CakeRuntime.typeOf(a).label} が渡されました"
        )
    }

    private fun invoke(m: Method, receiver: Any?, args: List<Any>): Any = try {
        val ps = m.parameterTypes
        val r = m.invoke(receiver, *Array(args.size) { toJavaArg(args[it], ps[it]) }) ?: Unit
        if (JavaArgs.throwing(m)) BuiltinResult.value(r) else r
    } catch (e: InvocationTargetException) {
        val t = e.targetException
        if (JavaArgs.throwing(m)) BuiltinResult.failure(t)
        else if (t is CakeError || t is ReturnSignal) throw t // Cake 側の例外と return は、そのまま通す
        else throw JavaThrown("${owner.simpleName}.$name が例外を投げました: $t", t)
    } catch (e: ReflectiveOperationException) {
        throw RuntimeException("${owner.simpleName}.$name を呼べません: $e")
    }
}
