package org.crpth.cake

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 対話モード。> で始まる行が入力（続きの行は .）、ほかは出力 */
class ReplTest {
    private fun session(script: String, dir: File = File(".")) {
        val text = script.trimIndent()
        val input = ArrayDeque(text.lines().filter { it.startsWith("> ") || it.startsWith(". ") || it == "." })
        val log = StringBuilder()
        Repl(dir, { prompt ->
            input.removeFirstOrNull()?.also {
                assertEquals(prompt == "cake> ", it[0] == '>', "続きの行か: $it")
                log.append(it).append('\n')
            }?.drop(2)
        }, { log.append(it) }).run()
        assertEquals(text, log.toString().trimEnd())
    }

    @Test fun values() = session("""
        > 1 + 2
        3
        > let xs: #(1, 2, 3)
        > xs${'$'}map { x | x * 2 }
        [2, 4, 6]
        > :type xs
        Seq<Int>
        > "a" ~ out
        a
        > unit
        > { n@Int | n + 1 }
        （Int -> Int）
        > 
        > :nothing
        不明なコマンドです: :nothing（:help で一覧を表示します）
        > :quit
    """)

    /** README.md の例 */
    @Test fun readme() {
        val example = File("README.md").readText().replace("\r\n", "\n").substringAfter("```text\ncake> ").substringBefore("\n```")
        session("> " + example.replace("\ncake> ", "\n> ").replace("\n  ... ", "\n. "))
    }

    @Test fun manyLines() = session("""
        > let g: { a |
        .     let b: a + 1
        . 
        .     b * 2
        . }
        > 1 ~ g
        4
        > #(1,
        . 2)
        [1, 2]
        > {
        . 
        . 
        エラー: 入力4:3:1: パースエラー: '}' が必要です
    """)

    /** 宣言し直しても、前の関数は前のものを使い続ける */
    @Test fun redeclare() = session("""
        > let x: 1
        > let f: { y@Int | x + y }
        > let x: "a"
        > let x: x + "b"
        > x
        ab
        > :type x
        String
        > 1 ~ f
        2
        > let P: [x@Int]
        > let show<P>: { p | "1 つ目" }
        > let show<Int>: { n | "Int" }
        > let p: 1 ~ P
        > let P: [s@String]
        > let show<P>: { p | "2 つ目" }
        > #(p ~ show, ("a" ~ P) ~ show, 3 ~ show)
        [1 つ目, 2 つ目, Int]
        > let show<Int>: { n | "新しい Int" }
        > #(p ~ show, 3 ~ show)
        [1 つ目, 新しい Int]
        > namespace P { let twice: { self | self${'$'}s + self${'$'}s } }
        > ("a" ~ P)${'$'}twice
        aa
        > let map: 1
        エラー: 入力19:1:1: 型エラー: map は既に宣言されています
    """)

    /** 止まった文より前の宣言は残り、型エラーなら何も残らない */
    @Test fun errors() = session("""
        > let a: 5; let b: 1 / 0; let c: 2
        エラー: 入力1:1:18: / by zero
        > a
        5
        > let b: "s"
        > b
        s
        > let d: 1; "a" * 2
        エラー: 入力5:1:11: 型エラー: * に使えない型です: String と Int
        > d
        エラー: 入力6:1:1: 型エラー: 未定義の変数: d
        > let f: { n | (n ~ f) + 1 }
        > 1 ~ f
        エラー: 再帰が深すぎます
        > :reset
        宣言をすべて消しました
        > a
        エラー: 入力9:1:1: 型エラー: 未定義の変数: a
    """)

    @Test fun uses() {
        val dir = Files.createTempDirectory("cake").toFile()
        File(dir, "lib.cake").writeText("let twice: { n@Int | n * 2 }")
        session("""
            > use `lib`
            > 4 ~ twice
            8
            > use `nothing`
            エラー: 入力3:1:1: use: ファイルが見つかりません: nothing
            > use java.awt.Point
            > use java.util.*
            > (1, 2) ~ Point<Int, Int>
            java.awt.Point[x=1,y=2]
            > unit ~ ArrayList
            []
            > let Point: 7
            > Point
            7
            > 4 ~ twice
            8
        """, dir)
        dir.deleteRecursively()
    }

    @Test fun stop() {
        val input = ArrayDeque(listOf("let n: 3", "let spin: { true }", "{ unit ~ spin } ~ loop", "let again: { n | n ~ again }", "1 ~ again", "n"))
        val out = StringBuilder()
        val repl = Repl(File("."), { input.removeFirstOrNull() }, { out.append(it) })
        val t = Thread(null, { repl.run() }, "repl", 64L shl 20).apply { isDaemon = true; start() }
        val end = System.currentTimeMillis() + 30_000
        while (t.isAlive && System.currentTimeMillis() < end) {
            Thread.sleep(300)
            repl.stop()
        }
        assertTrue(!t.isAlive, "止まらない: $out")
        assertTrue("計算を止めました" in out && out.trimEnd().endsWith("3"), "$out")
    }
}
