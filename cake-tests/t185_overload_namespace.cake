// namespace のオーバーロードを N.f と書いて呼ぶ: 結果の型が分かる
namespace N {
    let k<Int, Int>: { a@Int, b@Int | a + b }
    let k<Double, Double>: { a@Double, b@Double | a * b }
    let g<Function>: { f | unit ~ f }
    let g<_>: { v | v }
    let h<Int>: { x | "I" }
    let h<Int, Int>: { x, y | "II" }
    let t<Int>: { x@Int | x = 0 ~ if { 0 } { (x - 1) ~ t } }
    let t<String>: { x@String | x$length }
}
let a@Int: (1, 2) ~ N.k
let b@Double: (1.5, 2.0) ~ N.k
(a + 1, b / 2.0) ~ seq ~ outln
let add5: 5 ~ N.k
6 ~ add5 ~ outln
7 ~ (5 ~ N.k) ~ outln
{ "f" } ~ N.g ~ outln
3 ~ N.g ~ outln
let d@Dyn: 4
(d, 5) ~ N.k ~ outln
#(1, 2)$map { x | (x, 1) ~ N.k } ~ outln
100000 ~ N.t ~ outln
"abc" ~ N.t ~ outln
(1, _) ~ N.k ~ { f | 9 ~ f } ~ outln
N.g ~ #(1, 2)$map ~ outln
