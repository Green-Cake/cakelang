// 数とJava呼び出し
(1 + 2L) ~ outln
(1L ~ typeOf) ~ outln
(1.5f + 1) ~ outln
(7L / 2) ~ outln
(3 = 3L) ~ outln
(2 < 2.5f) ~ outln
let big: 3000000000L
(big * 2 + 1) ~ outln
let l@Long: 5
(l + 1) ~ outln
(l ~ typeOf) ~ outln
let dd@Double: 3
dd ~ outln
((3, Double) ~ is) ~ outln
(3.99 ~ toInt) ~ outln
(65 ~ toChar) ~ outln
(0 ~ "abc"$charAt) ~ outln
((0 ~ "b"$charAt) + 1) ~ outln
((0 ~ "b"$charAt) - (0 ~ "a"$charAt)) ~ outln

// 型の付いた関数（コンパイル版は JVM のプリミティブで受け渡す）
let lsum@Long -> Long -> Long: { n, acc | (n = 0) ~ if { acc } { (n - 1L, acc + n) ~ lsum } }
((100000L, 0L) ~ lsum) ~ outln
let favg@Float -> Float -> Float: { a, b | (a + b) / 2 }
((1.0f, 2.0f) ~ favg) ~ outln
let next@Char -> Char: { c | c + 1 }
((0 ~ "x"$charAt) ~ next) ~ outln
let sh@Short: 7 ~ toShort
let by@Byte: 300 ~ toByte
(sh + by) ~ outln
((sh + by) ~ typeOf) ~ outln
let P: [a@Long, b@Float, c@Char, d@Short, e@Byte, f@Double]
let p: (1, 2, 0 ~ "z"$charAt, sh, by, 9) ~ P
p ~ outln
(p$a + p$b) ~ outln
(p ~ [a: 5]) ~ outln
var total: 0L
1..5 ~ for { i | total: total + i }
total ~ outln
(7L % 4) ~ outln
(-2.7 ~ toInt) ~ outln
(3000000000L ~ toInt) ~ outln
(2.5 ~ round) ~ outln
(-2.5 ~ round) ~ outln
(1.5f ~ toDouble) ~ outln
#(1L, 2.5, 3) ~ collect ~ { xs | xs$sum } ~ outln
(5 ~ match { 5L => "five"; _ => "other" }) ~ outln
let dynadd: { a, b | a + b }
((1L, 2) ~ dynadd) ~ outln
((1.5f, 2L) ~ dynadd) ~ outln
(1L / 0) ~ outln
