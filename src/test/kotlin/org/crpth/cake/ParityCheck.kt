package org.crpth.cake

import org.crpth.cake.compile.CakeCompiler
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

/**
 * cake-tests/ の各 .cake を、インタプリタとコンパイル版の両方で実行して、出力とエラーが一致するかを調べる。
 *   名前が _typeerror.cake で終わるものは、型検査でエラーになることを確かめる（インタプリタは型検査をしないので比べない）。
 *   1行目が「// エラーの行: 3, 5」なら、型エラーの出る行がちょうどそのとおりになることも確かめる。
 *   名前が _parseerror.cake で終わるものは、両方が CakeError になり、1行目のコメント（// の後）の文を含むことも確かめる。
 *   名前が _warning.cake で終わるものは、両方が、1行目のコメントの文を含む警告を出すことも確かめる。ほかのものは、警告が出れば不一致。
 * run の形と、jar に書き出す形（クラスの名前が違い、Java 向けのメソッドが付く）の両方でコンパイルして、結果が同じことも確かめる。
 * 実行: このファイルの main を IntelliJ から実行（作業ディレクトリはプロジェクトのルート）
 */
fun main(args: Array<String>) {
    val dir = File(args.getOrElse(0) { "cake-tests" })
    val files = dir.listFiles { f -> f.isFile && f.extension == "cake" }!!.sortedBy { it.name }
    var pass = 0
    var fail = 0
    for (f in files) {
        val ok = if (f.name.endsWith("_typeerror.cake")) {
            var errors = emptyList<CakeError>()
            val (_, err, _) = capture { try { CakeCompiler.compile(f) } catch (e: CakeError) { errors = e.all; throw e } }
            val lines = f.useLines { it.first() }.substringAfter("// エラーの行: ", "").takeIf { it.isNotEmpty() }
            val found = errors.joinToString { "${it.trace.firstOrNull()?.line}" }
            report(f, err.contains("型エラー") && (lines == null || lines.trim() == found),
                "型エラーになるはず（行: ${lines ?: "どこでも"}、実際: $found）: " + errors.joinToString("") { "\n  ${it.message}" }.ifEmpty { err.ifEmpty { "エラーなし" } })
        } else {
            val (iOut, iErr, iWarn) = capture { CakeRuntime(f.absoluteFile.parentFile).runFile(f) }
            val (cOut, cErr, cWarn) = capture { CakeCompiler.compile(f).run(CakeRuntime(f.absoluteFile.parentFile)) }
            val jar = capture { CakeCompiler.compileJar(f).run(CakeRuntime(f.absoluteFile.parentFile)) }
            val jarOk = jar == Triple(cOut, cErr, cWarn)
            fun norm(e: String) = e.lineSequence().first().replace(f.absolutePath, f.name).replace(f.path, f.name).replace(Regex("<PRELUDE ([^>]*)>"), "$1")
            val first = f.useLines { it.first() }.removePrefix("//").trim()
            val expected = if (f.name.endsWith("_parseerror.cake")) first else null
            val asExpected = expected == null || (iErr.startsWith("CakeError: ") && iErr.contains("パースエラー: $expected"))
            val warnings = listOf(iWarn, cWarn).map { w -> w.lines().filter { it.startsWith("警告: ") } }
            val warnOk = if (f.name.endsWith("_warning.cake")) norm(iWarn) == norm(cWarn) && warnings.all { w -> w.any { first in it } } else warnings.all { it.isEmpty() }
            report(f, iOut == cOut && norm(iErr) == norm(cErr) && asExpected && warnOk && jarOk,
                (if (asExpected) "" else "\n  期待するエラー: $expected") + (if (warnOk) "" else "\n  警告: $warnings") + (if (jarOk) "" else "\n  jar の形: ${jar.first} ${jar.second} ${jar.third}") + "\n  インタプリタ: $iOut ${norm(iErr)}\n  コンパイル版: $cOut ${norm(cErr)}")
        }
        if (ok) pass++ else fail++
    }
    println("一致 $pass / 不一致 $fail")
    finish(pass, fail)
}

/** -Dcake.strict=true（gradlew の -Pstrict）なら、不一致があるか、1 つも調べていないときに、失敗として終わる */
internal fun finish(pass: Int, fail: Int) {
    if (System.getProperty("cake.strict") == "true" && (fail > 0 || pass == 0)) kotlin.system.exitProcess(1)
}

/** GitHub Actions で動いているときは、不一致の中身を、実行結果のページにも出す */
internal fun annotate(name: String, detail: String) {
    if (System.getenv("GITHUB_ACTIONS") != "true") return
    println("::error title=$name::" + detail.take(3000).trim().replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A"))
}

private fun report(f: File, ok: Boolean, detail: String): Boolean {
    println((if (ok) "OK   " else "NG   ") + f.name + if (ok) "" else detail)
    if (!ok) annotate(f.name, detail)
    return ok
}

/** 標準出力、エラー、標準エラー出力 */
private fun capture(block: () -> Any?): Triple<String, String, String> {
    val old = System.out
    val oldErr = System.err
    val buf = ByteArrayOutputStream()
    val errBuf = ByteArrayOutputStream()
    System.setOut(PrintStream(buf, true, "UTF-8"))
    System.setErr(PrintStream(errBuf, true, "UTF-8"))
    val err = try {
        block(); ""
    } catch (e: Throwable) {
        "${e.javaClass.simpleName}: ${e.message}"
    } finally {
        System.setOut(old)
        System.setErr(oldErr)
    }
    return Triple(buf.toString("UTF-8"), err, errBuf.toString("UTF-8"))
}
