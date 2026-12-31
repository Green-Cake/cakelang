package org.crpth.cake.compile

import org.crpth.cake.*
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.type.BuiltinMaybe
import org.crpth.cake.type.CakeMaybe
import org.crpth.cake.type.CakeTypeObject
import org.crpth.cake.type.MaybeValue
import org.crpth.cake.type.ResultError
import org.crpth.cake.type.ResultValue
import java.io.File
import java.io.InputStreamReader
import java.util.Collections
import java.util.Optional
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Function

// ============================================================
// 書き出した jar のクラスを Java から使うときの実行時サポート（書き出しは JavaExport.kt）
//
// 生成したメソッドは、引数を Object[] に入れて call か member を呼ぶ。
// 最初に使ったときに Cake のファイルの直下を1度だけ実行する。
//
// conv … 値の直し方を表す文字列（前置記法）
//   .    そのまま（数、String、レコードなど）       V    Unit（Java では null。メソッドの引数と戻り値には現れない）
//   L x  Seq ⇔ java.util.List                      O x  Maybe ⇔ java.util.Optional
//   M k v  Dict ⇔ java.util.Map                   S x  Set ⇔ java.util.Set
//   R x  Result ⇒ x（失敗なら例外を投げる。メソッドの戻り値だけ）
//   F a b  関数 ⇔ java.util.function.Function       D    型が分からない（値を見て、上のどれかで直す）
// メソッドの conv は、引数のものを順に並べ、最後に戻り値のものを置く。
// ============================================================

object CakeApi {

    // ---- プログラムの起動 ----

    private class Program { var runtime: CakeRuntime? = null; var error: Throwable? = null }
    private val programs = Collections.synchronizedMap(java.util.WeakHashMap<Class<*>, Program>())

    /** 入口のクラス entry のプログラムを、まだなら実行する */
    private fun runtime(entry: Class<*>): CakeRuntime {
        val p = programs.computeIfAbsent(entry) { Program() }
        synchronized(p) {
            p.error?.let { throw IllegalStateException("Cake のプログラムの実行に失敗しています: ${it.message}", it) }
            p.runtime?.let { return it }
            // ほかの jar のプログラムが先に動いていれば、その Seq、Maybe、Result を共有する
            val rt = synchronized(programs) { CakeRuntime(File("."), guest = CakeSeq.ready) }
            p.runtime = rt // 実行中に自分の API を呼ばれても、もう一度は始めない
            try {
                val loader = entry.classLoader
                Class.forName(entry.name, true, loader)
                val e = ProgramRegistry.of(loader, entry.name)
                val program = CakeLinker.collect(ResourceSourceSet.load(loader, entry.name))
                CakeLinker.runMain(e, rt, CakeLinker.link(program, e, rt.scope.localNames().toSet()))
            } catch (t: Throwable) {
                p.runtime = null
                p.error = t
                throw t
            }
            return rt
        }
    }

    /** Shape.Circle のような道筋の値 */
    private fun find(entry: Class<*>, path: String): Any {
        val rt = runtime(entry)
        val names = path.split('.')
        var v: Any = rt.rootScope.find(names[0])?.getValue(emptyList()) ?: error("$path はありません")
        for (n in names.drop(1)) v = when (v) {
            is CakeNamespace -> v.get(rt, n)
            is NamespaceOwner -> v.namespace(rt).get(rt, n)
            else -> error("$path はありません")
        }
        return v
    }

    // ---- 生成したクラスから呼ぶ ----

    @JvmStatic fun type(entry: Class<*>, path: String): CakeTypeObject = find(entry, path) as CakeTypeObject

    /** enum の、フィールドのないバリアントの値 */
    @JvmStatic fun constant(entry: Class<*>, path: String): Any = find(entry, path)

    /** path の関数に args を渡した結果（引数がなければ、値そのもの）*/
    @JvmStatic fun call(entry: Class<*>, path: String, conv: String, args: Array<Any?>): Any? = apply(find(entry, path), conv, args, null, runtime(entry))

    /** self のメンバー name に、args と self を渡した結果 */
    @JvmStatic fun member(self: CakeObject, name: String, conv: String, args: Array<Any?>): Any? {
        val t = self.type
        t.ancestors().forEach { it.initialize() }
        val field = t.fields.indexOfFirst { it.name == name } // impl<Trait> x@Int: フィールドで実装したもの
        if (field >= 0) return parsed(conv).last().toJava(self.cakeField(field), t.runtime!!)
        // let x@Int のような trait のメンバーは、値そのもの
        return apply(t.traitMember(name), conv, args, self.takeUnless { t.isProperty(name) }, t.runtime!!)
    }

    /** コンストラクタの引数を、フィールドの値に直す */
    @JvmStatic fun field(v: Any?, conv: String, entry: Class<*>): Any = parsed(conv).single().toCake(v, runtime(entry))

    /** 継承した型の、自分のフィールドの値から、すべてのフィールドの値を求める */
    @JvmStatic fun allFields(type: CakeTypeObject, own: Array<Any?>): Array<Any> = type.expand(own.map { it!! }).toTypedArray()

    /** フィールドの値を Java に渡す */
    @JvmStatic fun result(v: Any, conv: String, self: CakeObject): Any? = parsed(conv).single().toJava(v, self.type.runtime!!)

    private fun apply(f0: Any, conv: String, args: Array<Any?>, self: Any?, rt: CakeRuntime): Any? {
        val cs = parsed(conv)
        var f = f0
        var i = 0
        // Unit を受け取る引数（V）は、Java のメソッドにはないので補う
        for (c in cs.dropLast(1)) f = (f as CakeFunction).run(if (c === Conv.Unit_) Unit else c.toCake(args[i++], rt))
        if (self != null) f = (f as CakeFunction).run(self)
        return cs.last().toJava(f, rt)
    }

    // ---- 値の直し方 ----

    private val cache = ConcurrentHashMap<String, List<Conv>>()
    private fun parsed(s: String): List<Conv> = cache.getOrPut(s) {
        var i = 0
        fun one(): Conv = when (s[i++]) {
            '.' -> Conv.Same
            'V' -> Conv.Unit_
            'D' -> Conv.Dynamic
            'L' -> Conv.Lst(one())
            'O' -> Conv.Opt(one())
            'R' -> Conv.Res(one())
            'M' -> Conv.Dct(one(), one())
            'S' -> Conv.St(one())
            'F' -> Conv.Fn(one(), one())
            else -> error("conv: $s")
        }
        buildList { while (i < s.length) add(one()) }
    }

    // ---- dict.cake の Dict と Set ----

    private fun libraryType(rt: CakeRuntime, name: String) =
        (rt.rootScope.find(name)?.getValue(emptyList()) as? CakeTypeObject)?.takeIf { it.runtime === rt && it.source?.pos?.file?.endsWith("dict.cake>") == true }
    private fun has(rt: CakeRuntime, name: String) = libraryType(rt, name) != null
    private fun isLibrary(v: CakeObject, rt: CakeRuntime, name: String) = libraryType(rt, name)?.let { v.type === it } == true
    /** Dict.of か Set.of で作る */
    private fun library(rt: CakeRuntime, name: String, v: Any): Any = (libraryType(rt, name)!!.member("of") as CakeFunction).run(v)
    private fun toJavaOf(v: Any): Any = ((v as CakeObject).type.member("toJava") as CakeFunction).run(v)

    private sealed class Conv {
        abstract fun toCake(v: Any?, rt: CakeRuntime): Any
        abstract fun toJava(v: Any, rt: CakeRuntime): Any?

        protected fun need(v: Any?): Any = v ?: throw NullPointerException("Cake に null は渡せません（ないことを表すときは Optional.empty()）")

        object Same : Conv() {
            override fun toCake(v: Any?, rt: CakeRuntime) = need(v)
            override fun toJava(v: Any, rt: CakeRuntime): Any? = if (v === Unit) null else v
        }
        object Unit_ : Conv() {
            override fun toCake(v: Any?, rt: CakeRuntime): Any = Unit
            override fun toJava(v: Any, rt: CakeRuntime): Any? = null
        }
        class Lst(val c: Conv) : Conv() {
            override fun toCake(v: Any?, rt: CakeRuntime): Any = when (need(v)) {
                is ISeq -> v!!
                is Iterable<*> -> CakeSeq((v as Iterable<*>).map { c.toCake(it, rt) })
                else -> throw IllegalArgumentException("List が必要です: $v")
            }
            override fun toJava(v: Any, rt: CakeRuntime): Any? = Collections.unmodifiableList((seqOf(v) ?: error("Seq ではありません: $v")).items().map { c.toJava(it, rt) })
        }
        class Opt(val c: Conv) : Conv() {
            override fun toCake(v: Any?, rt: CakeRuntime): Any = when (need(v)) {
                is CakeMaybe -> v!!
                is Optional<*> -> BuiltinMaybe.of((v as Optional<*>).orElse(null)?.let { c.toCake(it, rt) })
                else -> throw IllegalArgumentException("Optional が必要です: $v")
            }
            override fun toJava(v: Any, rt: CakeRuntime): Any? = if (v is MaybeValue) Optional.ofNullable(c.toJava(v.f0, rt)) else Optional.empty<Any>()
        }
        class Res(val c: Conv) : Conv() {
            override fun toCake(v: Any?, rt: CakeRuntime): Any = need(v)
            override fun toJava(v: Any, rt: CakeRuntime): Any? = when (v) {
                is ResultValue -> c.toJava(v.f0, rt)
                is ResultError -> throw v.f0 as Throwable
                else -> c.toJava(v, rt)
            }
        }
        class Fn(val a: Conv, val b: Conv) : Conv() {
            override fun toCake(v: Any?, rt: CakeRuntime): Any = when (need(v)) {
                is FromCake -> (v as FromCake).fn
                is CakeFunction -> v!!
                is Function<*, *> -> object : CakeFunction {
                    @Suppress("UNCHECKED_CAST")
                    override fun run(arg: Any): Any = b.toCake((v as Function<Any?, Any?>).apply(a.toJava(arg, rt)), rt)
                }
                else -> throw IllegalArgumentException("Function が必要です: $v")
            }
            override fun toJava(v: Any, rt: CakeRuntime): Any? = FromCake(v as CakeFunction, a, b, rt)
        }
        /** Dict ⇔ Map。並びは入れた順のまま */
        class Dct(val k: Conv, val c: Conv) : Conv() {
            override fun toCake(v: Any?, rt: CakeRuntime): Any = when (need(v)) {
                is Map<*, *> -> {
                    val m = LinkedHashMap<Any, Any>()
                    (v as Map<*, *>).forEach { (a, b) -> m[k.toCake(a, rt)] = c.toCake(b, rt) }
                    library(rt, "Dict", m)
                }
                is CakeObject -> v!!
                else -> throw IllegalArgumentException("Map が必要です: $v")
            }
            override fun toJava(v: Any, rt: CakeRuntime): Any? {
                val m = LinkedHashMap<Any?, Any?>()
                (toJavaOf(v) as Map<*, *>).forEach { (a, b) -> m[k.toJava(a!!, rt)] = c.toJava(b!!, rt) }
                return Collections.unmodifiableMap(m)
            }
        }
        /** Set ⇔ java.util.Set */
        class St(val c: Conv) : Conv() {
            override fun toCake(v: Any?, rt: CakeRuntime): Any = when (need(v)) {
                is Collection<*> -> library(rt, "Set", CakeSeq((v as Collection<*>).map { c.toCake(it, rt) }))
                is CakeObject -> v!!
                else -> throw IllegalArgumentException("Set が必要です: $v")
            }
            override fun toJava(v: Any, rt: CakeRuntime): Any? =
                Collections.unmodifiableSet((toJavaOf(v) as Set<*>).mapTo(LinkedHashSet()) { c.toJava(it!!, rt) })
        }
        object Dynamic : Conv() {
            private val list = Lst(this)
            private val opt = Opt(this)
            private val fn = Fn(this, this)
            private val dict = Dct(this, this)
            private val set = St(this)
            override fun toCake(v: Any?, rt: CakeRuntime): Any = when (need(v)) {
                is CakeObject, is ISeq, is CakeFunction -> v!!
                is List<*> -> list.toCake(v, rt)
                is Map<*, *> -> if (has(rt, "Dict")) dict.toCake(v, rt) else v!!
                is Set<*> -> if (has(rt, "Set")) set.toCake(v, rt) else v!!
                is Optional<*> -> opt.toCake(v, rt)
                is Function<*, *> -> fn.toCake(v, rt)
                else -> v!!
            }
            override fun toJava(v: Any, rt: CakeRuntime): Any? = when (v) {
                Unit -> null
                is CakeMaybe -> opt.toJava(v, rt)
                is CakeObject -> if (isLibrary(v, rt, "Dict")) dict.toJava(v, rt) else if (isLibrary(v, rt, "Set")) set.toJava(v, rt) else v
                is CakeTypeObject -> v
                is ISeq -> list.toJava(v, rt)
                is CakeFunction -> fn.toJava(v, rt)
                else -> v
            }
        }
    }

    /** Java に渡した Cake の関数 */
    private class FromCake(val fn: CakeFunction, private val a: Conv, private val b: Conv, private val rt: CakeRuntime) : Function<Any?, Any?> {
        override fun apply(x: Any?): Any? = b.toJava(fn.run(a.toCake(x, rt)), rt)
        override fun toString() = fn.toString()
    }
}
