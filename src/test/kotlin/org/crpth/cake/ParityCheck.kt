package org.crpth.cake

import org.crpth.cake.compile.CakeCompiler
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

/**
 * cake-tests/ の各 .cake を、インタプリタとコンパイル版の両方で実行して、出力とエラーが一致するかを調べる。
 *   名前が _typeerror.cake で終わるものは、型検査でエラーになることを確かめる（インタプリタは型検査をしないので比べない）。
 *   名前が _parseerror.cake で終わるものは、両方が CakeError になり、1行目のコメント（// の後）の文を含むことも確かめる。
 * 実行: このファイルの main を IntelliJ から実行（作業ディレクトリはプロジェクトのルート）
 */
fun main(args: Array<String>) {
    val dir = File(args.getOrElse(0) { "cake-tests" })
    val files = dir.listFiles { f -> f.isFile && f.extension == "cake" }!!.sortedBy { it.name }
    var pass = 0
    var fail = 0
    for (f in files) {
        val ok = if (f.name.endsWith("_typeerror.cake")) {
            val (_, err) = capture { CakeCompiler.compile(f) }
            report(f, err.contains("型エラー"), "型エラーになるはず: ${err.ifEmpty { "エラーなし" }}")
        } else {
            val (iOut, iErr) = capture { CakeRuntime(f.absoluteFile.parentFile).runFile(f) }
            val (cOut, cErr) = capture { CakeCompiler.compile(f).run(CakeRuntime(f.absoluteFile.parentFile)) }
            fun norm(e: String) = e.lineSequence().first().replace(f.absolutePath, f.name).replace(f.path, f.name).replace(Regex("<PRELUDE ([^>]*)>"), "$1")
            val expected = if (f.name.endsWith("_parseerror.cake")) f.useLines { it.first() }.removePrefix("//").trim() else null
            val asExpected = expected == null || (iErr.startsWith("CakeError: ") && iErr.contains("パースエラー: $expected"))
            report(f, iOut == cOut && norm(iErr) == norm(cErr) && asExpected,
                (if (asExpected) "" else "\n  期待するエラー: $expected") + "\n  インタプリタ: $iOut ${norm(iErr)}\n  コンパイル版: $cOut ${norm(cErr)}")
        }
        if (ok) pass++ else fail++
    }
    println("一致 $pass / 不一致 $fail")
}

private fun report(f: File, ok: Boolean, detail: String): Boolean {
    println((if (ok) "OK   " else "NG   ") + f.name + if (ok) "" else detail)
    return ok
}

private fun capture(block: () -> Any?): Pair<String, String> {
    val old = System.out
    val buf = ByteArrayOutputStream()
    System.setOut(PrintStream(buf, true, "UTF-8"))
    val err = try {
        block(); ""
    } catch (e: Throwable) {
        "${e.javaClass.simpleName}: ${e.message}"
    } finally {
        System.setOut(old)
    }
    return buf.toString("UTF-8") to err
}
