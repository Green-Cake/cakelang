// 実行中のプログラムの中で、Cake のソースを実行する（CakeSession）
use org.crpth.cake.CakeSession
use org.crpth.cake.SessionOutput

let Printer: [tag@String] {
    @SessionOutput {
        impl let text: { s, self | ($tag + "text " + s$trim) ~ outln }
        impl let value: { v, self | ($tag + "value " + (v ~ str)) ~ outln }
        impl let error: { m, self | ($tag + "error " + m) ~ outln }
        impl let done: { ok, self | ($tag + "done " + ok) ~ outln }
    }
}
let s: ("> " ~ Printer) ~ CakeSession
let go: { src | ((src, "a.cake") ~ s$eval) ~ outln }

"let x: 1\nx + 1" ~ go                         // 式の値は value に渡る
"x + 10 ~ outln" ~ go                          // 宣言は次の実行に残る
"let x: 5\nx" ~ go                             // 宣言し直せる
"let k<Int>: { v | \"int\" }\nlet k<_>: { v | \"any\" }\n(1 ~ k, \"a\" ~ k) ~ seq" ~ go
"let k<Int>: { v | \"int2\" }\n1 ~ k" ~ go
"namespace A { let v: 1 }\nA.v" ~ go
"namespace A { let v: 2 }\nA.v" ~ go
"let f: { y | x + y }\nlet x: 100\n1 ~ f" ~ go
"x = 0 ~ if { 1 }" ~ go                        // else のない if の Null は表示しない
"let size: 1" ~ go                             // 組み込みの名前は宣言し直せない
"1 +" ~ go
"zzz" ~ go
"let P: [a@Int]\n(3 ~ P)$a" ~ go
"(#(3, 1, 2)$sort, #(1, 2)$max) ~ seq" ~ go
"let loopf: { n | (n ~ loopf) + 1 }\n1 ~ loopf" ~ go

// 先に実行しておくソース。最後の関数は、値を渡す前に通す
let t: ("] " ~ Printer) ~ CakeSession
"use `dataframe`\nlet view<DataFrame>: { d | \"表 \" + (d$shape ~ str) }\nlet view<_>: { v | v }\nview" ~ t$prepare
("#(\"a,b\", \"1,2\") ~ IO.readCsv", "b.cake") ~ t$eval ~ outln
("#(\"a,b\", \"1,2\") ~ DataFrame.of", "b.cake") ~ t$eval ~ outln
("let DataFrame: 1", "b.cake") ~ t$eval ~ outln
("x", "b.cake") ~ t$eval ~ outln                // ほかのセッションの変数は見えない
#(3, 1)$sort ~ outln                            // 元のプログラムの Seq と Maybe は変わらない
(#(3, 1)$max ? 0) ~ outln
// セッションの Seq に足したメンバーと Dict は、呼び出し元のものと混ざらない
#(1, 2, 3)$groupBy { x | x % 2 } ~ outln
"#(1, 2, 3)$groupBy { x | x % 2 }" ~ go
"namespace Seq { let mine: { self | self$size } }\n#(1, 2)$mine" ~ go
"(#(1, 2) ~ Set.of)$groupBy { x | x } + #(3: #(3))" ~ go
let s2: ("2> " ~ Printer) ~ CakeSession
("[\"a,b\", \"1,2\"]" ~ { x | "let df: #(\"a,b\", \"1,2\") ~ IO.readCsv\ndf$rowCount" }, "b.cake") ~ s2$eval ~ outln
("#(\"k\": 1)#\"k\"", "b.cake") ~ s2$eval ~ outln
("use `dataframe`\n(df, DataFrame) ~ is", "b.cake") ~ s2$eval ~ outln
