package org.crpth.cake

import org.crpth.cake.compile.CakeCompiler
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import javax.tools.ToolProvider

// ============================================================
// java-tests/ の <名前>.cake を jar に書き出し、<名前>.java（class Main）から使って、
// 出力を <名前>.txt と比べる。
//   ・javac は警告もエラーにする（-Xlint:all -Werror）
//   ・別の JVM で、書き出した jar だけをクラスパスに入れて実行する
// ============================================================

fun main() {
    val dir = File("java-tests")
    var bad = 0
    val cases = dir.listFiles { f -> f.extension == "cake" }!!.sortedBy { it.name }
    for (cake in cases) {
        val expected = File(dir, cake.nameWithoutExtension + ".txt").takeIf { it.exists() }?.readText()?.replace("\r\n", "\n")?.trimEnd()
        val actual = try { use(cake, File(dir, cake.nameWithoutExtension + ".java")) } catch (e: Exception) { "失敗: $e" }
        if (actual == expected) println("OK ${cake.name}")
        else { bad++; "--- 期待\n$expected\n--- 実際\n$actual".let { println("NG ${cake.name}\n$it"); annotate(cake.name, it) } }
    }
    println("一致 ${cases.size - bad} / 不一致 $bad")
    finish(cases.size - bad, bad)
}

private fun use(cake: File, user: File): String {
    val tmp = Files.createTempDirectory("cake-java").toFile()
    try {
        val jar = File(tmp, "lib.jar")
        CakeCompiler.compileJar(cake).writeJar(jar)
        val src = File(tmp, "src/Main.java").also { it.parentFile.mkdirs(); user.copyTo(it) }
        val out = File(tmp, "out").also { it.mkdirs() }
        val err = java.io.ByteArrayOutputStream()
        val code = ToolProvider.getSystemJavaCompiler().run(null, null, err, "-encoding", "UTF-8", "-Xlint:all", "-Werror",
            "-cp", jar.path, "-d", out.path, src.path)
        if (code != 0) return "javac のエラー:\n" + err.toString()
        val log = File(tmp, "log.txt")
        val exe = File(System.getProperty("java.home"), "bin/java").path
        val run = ProcessBuilder(exe, "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "-Djava.awt.headless=true",
            "-cp", jar.path + File.pathSeparator + out.path, "Main").redirectErrorStream(true).redirectOutput(log).start()
        if (!run.waitFor(60, TimeUnit.SECONDS)) { run.destroyForcibly(); return "60 秒で終わりません" }
        return log.readText().replace("\r\n", "\n").trimEnd()
    } finally {
        tmp.deleteRecursively()
    }
}
