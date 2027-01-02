package org.crpth.cake

import org.crpth.cake.compile.CakeCompiler
import org.crpth.cake.compile.checkAndRunFile
import java.io.File

private val MODES = setOf("itr", "check", "run", "jar")

fun main(args0: Array<String>) {

    if (args0.singleOrNull() in setOf("--version", "-v", "version")) {
        println("Cake " + Repl.version() + "（Java " + System.getProperty("java.version") + "）")
        return
    }
    if (args0.isEmpty()) {
        Repl.start()
        return
    }
    // cake hello.cake は、cake run hello.cake と同じ
    val args = if (args0.size == 1 && args0[0] !in MODES && (args0[0].endsWith(".cake") || File(args0[0]).isFile)) arrayOf("run", args0[0]) else args0

    if (args.size < 2) {
        System.err.println(
            """
            使い方:
              （何も付けない）             対話モード。1 行ずつ打って、すぐに結果を見る
              <file.cake>                  run と同じ
              itr   <file.cake>            インタプリタで実行する（型検査なし）
              check <file.cake>            型検査をしてからインタプリタで実行する
              run   <file.cake>            JVM バイトコードにコンパイルして、その場で実行する
              jar   <file.cake> <out.jar> [パッケージ]
                                           単独で動く jar に書き出す（java -jar out.jar で実行）
                                           Java からも、普通のクラスとして使える
              --version                    版を表示する
            """.trimIndent()
        )
        return
    }

    val file = File(args[1])
    if (args[0] in MODES && !file.isFile) {
        System.err.println("エラー: ファイルが見つかりません: $file")
        return
    }
    try {
        when (args[0]) {
            "itr" -> CakeRuntime(file.absoluteFile.parentFile).runFile(file)
            "check" -> CakeRuntime(file.absoluteFile.parentFile).checkAndRunFile(file)
            "run" -> CakeCompiler.compile(file).run(CakeRuntime(file.absoluteFile.parentFile))
            "jar" -> CakeCompiler.compileJar(file, args.getOrNull(3)).writeJar(File(args.getOrElse(2) { file.nameWithoutExtension + ".jar" }))
            else -> System.err.println("不明なモードです: ${args[0]}")
        }
    } catch (e: CakeError) {
        System.err.println(e.report())
    }

}
