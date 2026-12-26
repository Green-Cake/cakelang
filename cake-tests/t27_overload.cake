let show<Int>: { x | "int:" + x }
let show<String>: { x | "str:" + x }
let show<_>: { x | "any:" + x }
1 ~ show ~ outln
"a" ~ show ~ outln
1.5 ~ show ~ outln
true ~ show ~ outln

// 最も具体的な候補（宣言した順ではなく）
let area<_>: { s | "unknown" }
let P: [w@Int, h@Int]
let area<P>: { p | p$w * p$h }
((3, 4) ~ P) ~ area ~ outln

// 2 引数。途中までの適用（候補が1つに決まれば）
let add<Int, Int>: { a, b | a + b }
let add<String, String>: { a, b | a + b }
(1, 2) ~ add ~ outln
("x", "y") ~ add ~ outln
let inc: 1 ~ add
10 ~ inc ~ outln

// 型が Dyn の引数は実行時に選ぶ
let pick: { v | v ~ show }
5 ~ pick ~ outln
"z" ~ pick ~ outln

// 関数の中で使う。後で宣言した候補も見える
let twice<Int>: { x | x * 2 }
let useLater: { (3 ~ twice) + (2.5 ~ twice) }
let twice<Double>: { x | x * 2.0 }
(unit ~ useLater) ~ outln

// 型を指定して取り出す
(7 ~ show<String>) ~ outln
let fact<Int>: { n | (n <= 1) ~ if { 1 } { n * ((n - 1) ~ fact) } }
10 ~ fact ~ outln
