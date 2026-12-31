// Bool や数を返す関数どうしが末尾で呼び合っても、スタックを使わない
let even@Int -> Bool: { n | n = 0 ~ if { true } { (n - 1) ~ odd } }
let odd@Int -> Bool: { n | n = 0 ~ if { false } { (n - 1) ~ even } }
3000000 ~ even ~ outln
2999999 ~ even ~ outln
// 結果を、箱に入れない Bool として使う
let kind@Int -> String: { n | (n ~ even) && n > 2 ~ if { "大きい偶数" } { "ほか" } }
#(4, 2, 5)$map { n | n ~ kind } ~ outln
3 ~ even ~ not ~ outln

// 引数が2つ、match の枝、3つの関数の輪
let a@Int -> Int -> Int: { n, acc | n ~ match { 0 => acc; _ => { let m: n - 1; (m, acc + 1) ~ b } } }
let b@Int -> Int -> Int: { n, acc | n = 0 ~ if { acc } { (n - 1, acc + 1) ~ c } }
let c@Int -> Int -> Int: match { 0 => { acc | acc }; n => { acc | (n - 1, acc + 1) ~ a } }
((3000000, 0) ~ a) + 1 ~ outln
let down@Double -> Double: { x | x <= 0.0 ~ if { x } { (x - 1.0) ~ step } }
let step@Double -> Double: { x | x ~ down }
(3000000.0 ~ down) * 2.0 ~ outln

// 引数で受け取った関数と、var の関数
let go@(Int -> Int) -> Int -> Int: { f, n | n ~ f }
let viaArg@Int -> Int: { n | n = 0 ~ if { 7 } { (viaArg, n - 1) ~ go } }
3000000 ~ viaArg ~ outln
var next@(Int -> Int): { n | n }
let viaVar@Int -> Int: { n | n = 0 ~ if { 8 } { (n - 1) ~ next } }
next: viaVar
3000000 ~ viaVar ~ outln

// 自分への呼び出しと、ほかの関数への呼び出しが混ざる
let mix@Int -> Int -> Int: { n, acc |
    n = 0 ~ if { acc } { n % 2 = 0 ~ if { (n - 1, acc + 1) ~ mix } { (n - 1, acc) ~ mix2 } }
}
let mix2@Int -> Int -> Int: { n, acc | (n, acc) ~ mix }
(3000000, 0) ~ mix ~ outln
