// 違う型どうしの + - * /（@Add<右辺, 結果>）
let P: [n@Int] { @Add { impl let add: { o, self | ($n + o$n) ~ Self } } }
let D: [d@Int] {
    @Add<P, Self> { impl let add: { p, self | ($d + p$n) ~ Self } }
    @Sub<P, Self> { impl let sub: { p, self | ($d - p$n) ~ Self } }
    @Sub<Self, P> { impl let sub: { o, self | ($d - o$d) ~ P } }
    @Div<String, String> { impl let div: { s, self | $d + "/" + s } }
    @Mul<Double, Double> { impl let mul: { k, self | $d * k } }
}
let E: [e@Int] <- D[e]
let a: 10 ~ D
let p: 3 ~ P
a + p ~ outln
(a + p + p - p)$d + 1 ~ outln
(a - (4 ~ D))$n + 1 ~ outln
a / "x" ~ outln
(a * 2.5) + 1 ~ outln
a * 2.0 ~ outln
((5 ~ E) - p)$d ~ outln
(a - (4 ~ E))$n ~ outln
let M<T!>: enum { A[v@T!]; B; @Add<Int, Int> { impl let add: { k, self | self ~ match { A[_] => k; B => 0 } } } }
(1 ~ M.A) + 5 + 1 ~ outln
let Bag<T!>: trait { let x@Int }
let G: [v@T!] { @Add<Int, T!> { impl let add: { k, self | $v } } }
("s" ~ G) + 1 + "t" ~ outln
(5 ~ G) + 1 + 1 ~ outln
let S1: [s@String] { @Add<Int, String> { impl let add: { k, self | $s + "!" } }; @Mul<Int, Int> { impl let mul: { k, self | k + 1 } }; @Div<Self, Bool> { impl let div: { o, self | true } } }
let q: "z" ~ S1
(q + 1)$length + 1 ~ outln
let w@String: q + 1
w ~ outln
let fi@Int -> Int: { x | q * x }
(4 ~ fi) + (q * 2) ~ outln
q / q ~ if { "yes" } { "no" } ~ outln
q + 1 = "z!" ~ outln
let u@Double: q * 3
u ~ outln
#(q, q)$map { z | z * 2 } ~ outln
