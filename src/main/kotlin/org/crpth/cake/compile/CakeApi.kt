package org.crpth.cake.compile

import org.crpth.cake.*
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.type.BuiltinMaybe
import org.crpth.cake.type.CakeMaybe
import org.crpth.cake.type.CakeTypeObject
import org.crpth.cake.type.MaybeValue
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
            // ほかの jar のプログラムが先に動いていれば、その Seq と Maybe を共有する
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
    @JvmStatic fun call(entry: Class<*>, path: String, conv: String, args: Array<Any?>): Any? = apply(find(entry, path), conv, args, null)

    /** self のメンバー name に、args と self を渡した結果 */
    @JvmStatic fun member(self: CakeObject, name: String, conv: String, args: Array<Any?>): Any? {
        val t = self.type
        t.ancestors().forEach { it.initialize() }
        val field = t.fields.indexOfFirst { it.name == name } // impl<Trait> x@Int: フィールドで実装したもの
        if (field >= 0) return parsed(conv).last().toJava(self.cakeField(field))
        // let x@Int のような trait のメンバーは、値そのもの
        return apply(t.traitMember(name), conv, args, self.takeUnless { t.isProperty(name) })
    }

    /** コンストラクタの引数を、フィールドの値に直す */
    @JvmStatic fun field(v: Any?, conv: String): Any = parsed(conv).single().toCake(v)

    /** 継承した型の、自分のフィールドの値から、すべてのフィールドの値を求める */
    @JvmStatic fun allFields(type: CakeTypeObject, own: Array<Any?>): Array<Any> = type.expand(own.map { it!! }).toTypedArray()

    /** フィールドの値を Java に渡す */
    @JvmStatic fun result(v: Any, conv: String): Any? = parsed(conv).single().toJava(v)

    private fun apply(f0: Any, conv: String, args: Array<Any?>, self: Any?): Any? {
        val cs = parsed(conv)
        var f = f0
        var i = 0
        // Unit を受け取る引数（V）は、Java のメソッドにはないので補う
        for (c in cs.dropLast(1)) f = (f as CakeFunction).run(if (c === Conv.Unit_) Unit else c.toCake(args[i++]))
        if (self != null) f = (f as CakeFunction).run(self)
        return cs.last().toJava(f)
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
            'F' -> Conv.Fn(one(), one())
            else -> error("conv: $s")
        }
        buildList { while (i < s.length) add(one()) }
    }

    private sealed class Conv {
        abstract fun toCake(v: Any?): Any
        abstract fun toJava(v: Any): Any?

        protected fun need(v: Any?): Any = v ?: throw NullPointerException("Cake に null は渡せません（ないことを表すときは Optional.empty()）")

        object Same : Conv() {
            override fun toCake(v: Any?) = need(v)
            override fun toJava(v: Any): Any? = if (v === Unit) null else v
        }
        object Unit_ : Conv() {
            override fun toCake(v: Any?): Any = Unit
            override fun toJava(v: Any): Any? = null
        }
        class Lst(val c: Conv) : Conv() {
            override fun toCake(v: Any?): Any = when (need(v)) {
                is ISeq -> v!!
                is Iterable<*> -> CakeSeq((v as Iterable<*>).map(c::toCake))
                else -> throw IllegalArgumentException("List が必要です: $v")
            }
            override fun toJava(v: Any): Any? = Collections.unmodifiableList((seqOf(v) ?: error("Seq ではありません: $v")).items().map(c::toJava))
        }
        class Opt(val c: Conv) : Conv() {
            override fun toCake(v: Any?): Any = when (need(v)) {
                is CakeMaybe -> v!!
                is Optional<*> -> BuiltinMaybe.of((v as Optional<*>).orElse(null)?.let(c::toCake))
                else -> throw IllegalArgumentException("Optional が必要です: $v")
            }
            override fun toJava(v: Any): Any? = if (v is MaybeValue) Optional.ofNullable(c.toJava(v.f0)) else Optional.empty<Any>()
        }
        class Fn(val a: Conv, val b: Conv) : Conv() {
            override fun toCake(v: Any?): Any = when (need(v)) {
                is FromCake -> (v as FromCake).fn
                is CakeFunction -> v!!
                is Function<*, *> -> object : CakeFunction {
                    @Suppress("UNCHECKED_CAST")
                    override fun run(arg: Any): Any = b.toCake((v as Function<Any?, Any?>).apply(a.toJava(arg)))
                }
                else -> throw IllegalArgumentException("Function が必要です: $v")
            }
            override fun toJava(v: Any): Any? = FromCake(v as CakeFunction, a, b)
        }
        object Dynamic : Conv() {
            private val list = Lst(this)
            private val opt = Opt(this)
            private val fn = Fn(this, this)
            override fun toCake(v: Any?): Any = when (need(v)) {
                is CakeObject, is ISeq, is CakeFunction -> v!!
                is List<*> -> list.toCake(v)
                is Optional<*> -> opt.toCake(v)
                is Function<*, *> -> fn.toCake(v)
                else -> v!!
            }
            override fun toJava(v: Any): Any? = when (v) {
                Unit -> null
                is CakeMaybe -> opt.toJava(v)
                is CakeObject, is CakeTypeObject -> v
                is ISeq -> list.toJava(v)
                is CakeFunction -> fn.toJava(v)
                else -> v
            }
        }
    }

    /** Java に渡した Cake の関数 */
    private class FromCake(val fn: CakeFunction, private val a: Conv, private val b: Conv) : Function<Any?, Any?> {
        override fun apply(x: Any?): Any? = b.toJava(fn.run(a.toCake(x)))
        override fun toString() = fn.toString()
    }
}
