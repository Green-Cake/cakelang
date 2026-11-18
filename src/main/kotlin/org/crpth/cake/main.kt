package org.crpth.cake

import org.crpth.cake.node.INode
import org.crpth.cake.node.evalAt
import java.io.File
import java.io.OutputStream
import java.io.PrintStream
import kotlin.time.DurationUnit
import kotlin.time.measureTime

fun main(args: Array<String>) {

    when (args[0]) {
        "compile" -> File(args[2]).writeBytes(
            File(args[1]).inputStream().use { CakeBytecode.compile(it, args[1]) }
        )
        "run" -> CakeRuntime().execBytecode(File(args[1]).readBytes())
        "itr" -> CakeRuntime().runFile(File(args[1]))
        "testcompile" -> bench(args)
    }

}

fun bench(args: Array<String>) {

    val file = File(args[1])
    val source = file.readText()
    val bytes = CakeBytecode.compile(source.byteInputStream(), file.path)

    repeat(30) { round ->

        val out = System.out

        System.setOut(PrintStream(object : OutputStream() {
            override fun write(b: Int) {
            }
        }))

        // パースとデコードは、評価と分けて測る
        val node: INode
        val parseTime = measureTime { node = CakeParser(source.byteInputStream(), file.path).parse() }
        val back: INode
        val decodeTime = measureTime { back = CakeBytecode.decode(bytes) }

        // prelude を読み込む CakeRuntime の生成は、測定の外に出す
        val rt1 = CakeRuntime(file.absoluteFile.parentFile)
        val rt2 = CakeRuntime(file.absoluteFile.parentFile)
        val evalSrcTime = measureTime { node.evalAt(rt1) }
        val evalBcTime = measureTime { back.evalAt(rt2) }

        System.setOut(out)

        println("#$round parse=${parseTime.toString(DurationUnit.MILLISECONDS, 3)} " +
                "decode=${decodeTime.toString(DurationUnit.MILLISECONDS, 3)} " +
                "eval(src)=${evalSrcTime.toString(DurationUnit.MILLISECONDS, 3)} " +
                "eval(bc)=${evalBcTime.toString(DurationUnit.MILLISECONDS, 3)}")
    }
}
