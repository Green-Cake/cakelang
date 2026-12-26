// T? は Maybe<T>。Maybe の場所に T の値を渡すと、自動で Maybe.Value に包む
let f: { x@Int? | x }
(10 ~ f) ~ outln
(Maybe.Null ~ f) ~ outln
((3 ~ Maybe.Value) ~ f) ~ outln
let v@Maybe<Int>: 5
v ~ outln
let g: { x@Int | x * 2 }
((v ? 10) ~ g) ~ outln
((Maybe.Null ~ f ? 10) ~ g) ~ outln
// match でも同じ
let desc: { x@Int? | x ~ match { Value[n] => "値 " + n; Null => "なし" } }
(1 ~ desc) ~ outln
(Maybe.Null ~ desc) ~ outln
// 型の分からない値、Maybe を返す関数
let id: { x | x }
((7 ~ id) ~ desc) ~ outln
(("12" ~ tryInt) ~ desc) ~ outln
(("x" ~ tryInt) ~ desc) ~ outln
// 宣言と代入。中身の数も広げる
var d@Double?: 1
d ~ outln
d: 2
d ~ outln
d: Maybe.Null
d ~ outln
let s@Seq<Int>?: (1, 2) ~ seq
s ~ outln
// レコードとコピー、enum
let P: [name@String, age@Int?]
let p: ("a", 20) ~ P
p ~ outln
p ~ [age: 21] ~ outln
p ~ [age: Maybe.Null] ~ outln
(("b", Maybe.Null) ~ P)$age ? 0 ~ outln
let E: enum { A[x@Int?]; B }
(3 ~ E.A) ~ outln
// 戻り値
let half@Int -> Int?: { n | n % 2 = 0 ~ if { n / 2 } { Maybe.Null } }
(8 ~ half) ~ outln
(7 ~ half) ~ outln
let find@Int -> String?: { n |
    n = 1 ~ if { return "one" }
    n = 2 ~ if { return Maybe.Null }
    "many"
}
((1 ~ find), (2 ~ find), (3 ~ find)) ~ seq ~ outln
let m@Int? -> Int?: match { Value[1] => 100; Value[n] => n; Null => Maybe.Null }
((1 ~ m), (5 ~ m), (Maybe.Null ~ m)) ~ seq ~ outln
let h@Int? -> Int -> Int?: { a, b | (a ? 0) + b }
((1, 2) ~ h) ~ outln
((Maybe.Null, 2) ~ h) ~ outln
let it1@Int? -> Int?: { it }
(4 ~ it1) ~ outln
// 関数を渡す
let ap: { k@(Int? -> Int?) | 6 ~ k }
({ x | x ~ outln; x ? 0 } ~ ap) ~ outln
(half ~ { k@(Int -> Int?) | 9 ~ k }) ~ outln
let F: [run@(Int? -> Int)]
(5 ~ (({ x | x ~ outln; x ? 1 } ~ F)$run)) ~ outln
let cb@(Int -> Int)?: { x | x + 1 }
(3 ~ (cb ? { x | 0 })) ~ outln
(f ~ ((1, 2) ~ seq)$map) ~ outln
// 末尾呼び出しでもスタックを使わない
let down@Int -> Int?: { n | n = 0 ~ if { 42 } { (n - 1) ~ down } }
(100000 ~ down) ~ outln
let even@Int -> Bool?: { n | n = 0 ~ if { true } { (n - 1) ~ odd } }
let odd@Int -> Bool?: { n | n = 0 ~ if { false } { (n - 1) ~ even } }
(100001 ~ even) ~ outln
let loopNull@Int? -> Int: { n | (n ? 0) > 0 ~ if { ((n ? 0) - 1) ~ loopNull } { n ~ outln; 0 } }
(100000 ~ loopNull) ~ outln
// trait
let T: trait {
    let look@Int? -> Self -> String?
    let max@Int?
}
let R: [n@Int] {
    @T {
        impl let look: { k, self | k ~ outln; "k" + (k ? 0) }
        impl let max: 9
    }
}
let r: 1 ~ R
(3 ~ r$look) ~ outln
r$max ~ outln
let all: { t@T | (Maybe.Null ~ t$look) ~ outln; (8 ~ t$look) ~ outln; t$max ~ outln }
r ~ all
let Down: [from@Int] {
    @Seq { impl let iterator: { self | var n: $from; { n: n - 1; n >= 0 ~ if { n } { Maybe.Null } } } }
}
(3 ~ Down) ~ collect ~ outln
// Maybe の Maybe は自動では包まない
let mm@Int??: v ~ Maybe.Value
mm ~ outln
((mm ? Maybe.Null) ? 0) ~ outln
// 名前で引く変数や分割代入のある関数でも同じ
let old@Int? -> Int?: { x |
    namespace Q { let one: 1 }
    x ~ outln
    Q.one
}
(5 ~ old) ~ outln
// <Int?> とも書ける
let kind<Int?>: { x | "Maybe" }
let kind<Int>: { x | "Int" }
((v ~ kind), (1 ~ kind)) ~ seq ~ outln
// 中身の型が違う
(("a" ~ id) ~ f) ~ outln
