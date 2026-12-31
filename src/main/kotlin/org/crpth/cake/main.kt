package org.crpth.cake

import org.crpth.cake.compile.CakeCompiler
import org.crpth.cake.compile.checkAndRunFile
import java.io.File

fun main(args: Array<String>) {

    if (args.size < 2) {
        System.err.println(
            """
            使い方:
              itr   <file.cake>            インタプリタで実行する（型検査なし）
              check <file.cake>            型検査をしてからインタプリタで実行する
              run   <file.cake>            JVM バイトコードにコンパイルして、その場で実行する
              jar   <file.cake> <out.jar> [パッケージ]
                                           単独で動く jar に書き出す（java -jar out.jar で実行）
                                           Java からも、普通のクラスとして使える
            """.trimIndent()
        )
        return
    }

    val file = File(args[1])
    try {
        when (args[0]) {
            "itr" -> CakeRuntime(file.absoluteFile.parentFile).runFile(file)
            "check" -> CakeRuntime(file.absoluteFile.parentFile).checkAndRunFile(file)
            "run" -> CakeCompiler.compile(file).run(CakeRuntime(file.absoluteFile.parentFile))
            "jar" -> CakeCompiler.compileJar(file, args.getOrNull(3)).writeJar(File(args.getOrElse(2) { file.nameWithoutExtension + ".jar" }))
            else -> System.err.println("不明なモードです: ${args[0]}")
        }
    } catch (e: CakeError) {
        System.err.println("エラー: ${e.message}")
    }

}
