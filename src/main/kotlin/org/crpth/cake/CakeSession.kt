package org.crpth.cake

import org.crpth.cake.compile.CakeLinker
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.node.*
import org.crpth.cake.type.BuiltinMaybe
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** セッションで実行したソースの出力を受け取る。どのメソッドも、セッションのスレッドから呼ばれる */
interface SessionOutput {
    /** out と outln で書いた文字列 */
    fun text(s: String)
    /** ファイル直下に書いた式の値（unit と関数は除く）*/
    fun value(v: Any)
    fun error(message: String)
    /** start で始めた実行が終わった（ok … エラーがなかった）*/
    fun done(ok: Boolean)
}

/**
 * 実行中のプログラムの中で、Cake のソースを文字列から実行する（インタプリタ。型検査はしない）。
 *
 *   let s: output ~ CakeSession          output は SessionOutput を実装した値
 *   ("let x: 1", "a.cake") ~ s$eval      終わるまで待つ。エラーがなければ true
 *   ("x + 1", "a.cake") ~ s$start        待たない。終わると output の done を呼ぶ
 *
 * 宣言はセッションに残り、次の実行で使える。同じ名前で宣言し直すと置き換わる（組み込みと prepare の名前は置き換えられない）。
 * 呼び出し元のプログラムの変数は見えない。
 */
class CakeSession(private val output: SessionOutput) {

    private val rt = CakeRuntime(File("."), guest = true).also { it.output = output::text }
    private var view: CakeFunction? = null
    @Volatile private var running = 0

    // 実行はいつも同じスレッドで、順番に行う。深い再帰のために、スタックを大きくする
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(null, r, "cake-session", 256L shl 20).apply { isDaemon = true }
    }

    init { rt.rootScope.fixNames() }

    /** 実行中か、実行を待っているものがあるか */
    fun isBusy(): Boolean = running > 0

    /** 相対パスの use の基準 */
    fun setBaseDir(path: String) { submit { rt.baseDir = File(path).absoluteFile } }

    /**
     * 先に実行しておくソース（待たない）。宣言した名前は置き換えられなくなる。
     * 最後の式が関数なら、output の value に渡す前に、値をその関数に通す。
     */
    fun prepare(source: String) {
        submit {
            guarded {
                view = CakeParser(source, "<prepare>", UseReader.files(rt.baseDir)).parse().evalAt(rt) as? CakeFunction
                rt.rootScope.fixNames()
            }
        }
    }

    fun eval(source: String, name: String): Boolean = try {
        submit { run(source, name) }.get()
    } catch (e: ExecutionException) {
        throw e.cause ?: e
    }

    fun start(source: String, name: String) { submit { output.done(run(source, name)) } }

    private fun <T> submit(body: () -> T): java.util.concurrent.Future<T> {
        synchronized(this) { running++ }
        return worker.submit(Callable { try { body() } finally { synchronized(this) { running-- } } })
    }

    private fun run(source: String, name: String): Boolean = guarded {
        for (n in (CakeParser(source, name, UseReader.files(rt.baseDir)).parse()).children) {
            val v = n.evalAt(rt)
            if (isShown(n, v) && (v !is CakeFunction || v is ISeq)) output.value(view?.run(v) ?: v)
        }
    }

    private inline fun guarded(body: () -> Unit): Boolean = try {
        body(); true
    } catch (e: CakeError) {
        output.error(e.message); false
    } catch (e: StackOverflowError) {
        output.error("再帰が深すぎます"); false
    } catch (e: Exception) {
        output.error(e.message ?: e.toString()); false
    } finally {
        rt.scope = rt.rootScope
    }

    internal companion object {
        private val IF = setOf("if")

        /** 式の値を表示するか。宣言や代入、else のない if、unit の値は表示しない */
        fun isShown(n: INode, v: Any): Boolean = when (n) {
            is NodeVarDecl, is NodeDestructure, is NodePatternDecl, is NodeAssign, is NodeUse, is NodeNamespace, is NodeImpl -> false
            else -> v != Unit && !(n is NodeCall && CakeLinker.ifShape(n, IF)?.let { it.elseFn == null } == true && BuiltinMaybe.unwrap(v).let { it == Unit || it === BuiltinMaybe.nullValue })
        }
    }

}
