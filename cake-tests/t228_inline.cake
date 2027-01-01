// inline の引数: 受け取った関数を、その場で実行するか、実行しない。外側の関数へ戻る return を渡せる
let unless: { inline block, cond | cond ~ if { unit } { unit ~ block } }
let sign@Int -> String: { n |
    n > 0 ~ unless { return "0か負" }
    "正"
}
#(3, 0)$map { n | n ~ sign } ~ outln

// 型に書く形。ほかの inline の引数や、for に渡せる
let each2@inline (Int -> Unit) -> Seq<Int> -> Unit: { f, xs | xs ~ for { x | x ~ f; x ~ f } }
let twice@inline (Int -> Unit) -> Seq<Int> -> Unit: { f, xs | (f, xs) ~ each2; (f, xs) ~ each2 }
let firstBig@Seq<Int> -> Int: { xs | xs ~ each2 { let x: it; x > 3 ~ if { return x } }; -1 }
#(1, 2, 5, 7) ~ firstBig ~ outln
#(1, 2) ~ firstBig ~ outln
var total: 0
#(1, 2) ~ twice { x | total: total + x; unit }
total ~ outln

// trait のメソッドと、印を省いた実装
let Walker: trait { let walk@inline (Int -> Unit) -> Self -> Unit }
let Up: [n@Int] { @Walker { impl let walk: { f, self | $n ~ repeat { i | i ~ f }; unit } } }
let third@Walker -> Int: { w | { let i: it; i = 2 ~ if { return i * 100 } } ~ w$walk; -1 }
(5 ~ Up) ~ third ~ outln
(1 ~ Up) ~ third ~ outln

// 組み込みと標準ライブラリ
let a: { xs@Seq<Int> | xs$each { let x: it; x > 1 ~ if { return "each " + x } }; "なし" }
let b: { d@Dict<String, Int>, inline f | f ~ d$each; "dict" }
let c: { n | { return "run " + n } ~ run; "なし" }
let d: { n | let r: { return "try " + n } ~ try; "なし" }
let e: { n | loop { return "loop " + n }; "なし" }
let f: { m@Int? | m$map { return "map " + it }; "空" }
#(1, 2) ~ a ~ outln
(#("x": 1, "y": 2), { k, v | k + v ~ outln }) ~ b ~ outln
1 ~ c ~ outln
2 ~ d ~ outln
3 ~ e ~ outln
(4 ~ Maybe.Value) ~ f ~ outln
// 引数を書いた関数の return は、その関数から戻るだけなので、どこにでも渡せる
#(1, 2, 3)$map { x | x = 2 ~ if { return 0 }; x } ~ outln
let plain: { x | x = 1 ~ if { return "一" }; "ほか" }
1 ~ plain ~ outln
