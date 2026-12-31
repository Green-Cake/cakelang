package org.crpth.cake

import org.crpth.cake.compile.checkAndRunSource
import java.io.File

/**
 * ブラウザーの中で Cake を試すページ（playground/）の入口。
 * ブラウザー用の JVM（CheerpJ）の上で動き、script.js から呼ばれる。型検査をしてから、インタプリタで実行する。
 */
object Playground {

    /** 次の実行で使うランタイム。標準ライブラリの読み込みを、実行の前に済ませておく */
    private var next: CakeRuntime? = null

    private fun newRuntime() = CakeRuntime(File("."))

    @JvmStatic fun prepare() { if (next == null) next = newRuntime() }

    /** ソースを実行する。エラーがあれば、その説明を返す（なければ空の文字列）*/
    @JvmStatic fun run(source: String): String {
        val rt = next ?: newRuntime()
        next = null
        val out = StringBuilder()
        fun flush() {
            if (out.isEmpty()) return
            val s = out.toString()
            out.setLength(0)
            write(s)
        }
        var stopped = false
        rt.output = { s ->
            out.append(s)
            if (out.length >= BUFFER) flush() // JavaScript を呼ぶのは遅いので、まとめて渡す
        }
        val watch = CallWatch {
            flush()
            if (pause()) { stopped = true; throw RuntimeException(STOPPED) }
        }
        rt.watch = watch
        return try {
            rt.checkAndRunSource(source, "main.cake")
            ""
        } catch (e: CakeError) {
            when {
                stopped -> STOPPED
                // CheerpJ では、スタックがあふれると、説明のない ArithmeticException になることがある
                e.reason == "ArithmeticException" && watch.deepest >= DEEP -> TOO_DEEP
                else -> e.message
            }
        } catch (_: StackOverflowError) {
            TOO_DEEP
        } catch (e: Exception) {
            if (stopped) STOPPED else e.message ?: e.toString()
        } finally {
            flush()
        }
    }

    // ---- script.js で実装する ----

    /** 出力を画面に足す */
    @JvmStatic private external fun write(s: String)

    /** 画面の処理に順番をゆずる。停止ボタンが押されていれば true */
    @JvmStatic private external fun pause(): Boolean

    private const val BUFFER = 8192
    private const val DEEP = 100
    private const val STOPPED = "停止しました"
    private const val TOO_DEEP = "再帰が深すぎます（ブラウザーでは、数百回より深く呼べないことがあります）"
}
