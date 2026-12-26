let R: [title@String, n@Int, w@Double]
let r: ("a", 1, 2.0) ~ R
let r2: r ~ [title: "x"]
r2 ~ outln
r ~ R[n: 5, w: 3] ~ outln
r ~ outln
let bump: R[n: 100]
(#(r, r2) ~ collect ~ map { r | r ~ bump }) ~ outln
0..3 ~ for { i | i ~ out }
unit ~ outln
0..<3 ~ for { i | i ~ out }
unit ~ outln
let n: 4
(0..<n)$map { i | i * i } ~ outln
3 ~ repeat { i | ("i=" + i) ~ outln }
2 ~ repeat { it ~ out }
unit ~ outln
let f: { x | x > 0 && 10 / x > 2 }
(#(0, 1, 9) ~ collect ~ map { x | x ~ f }) ~ outln
let g: { x | x = 0 || 10 / x > 2 }
(#(0, 1, 9) ~ collect ~ map { x | x ~ g }) ~ outln
r$n > 0 && r$w < 3.0 ~ if { "yes" ~ outln } { "no" ~ outln }
let h: { m | m ~ match {
    Maybe.Value[v] => {
        let a: v + 1
        let b: a * 2
        b
    }
    Maybe.Null => { -1 }
} }
((3 ~ Maybe.Value) ~ h) ~ outln
(Maybe.Null ~ h) ~ outln
let b: unit ~ Builder
5 ~ repeat { i | i * i ~ b$add }
b$size ~ outln
(1, 99) ~ b$set
b$build ~ outln
b#1 ~ outln
({ b | 1 ~ b$add; (2, 3) ~ seq ~ b$addAll } ~ Seq.build) ~ outln
({ x | x % 2 } ~ ((1, 2, 3) ~ seq)$countBy) ~ outln

// && と || は短絡評価。~ より先に結び付く
let loud: { "called" ~ outln; true }
(false && (unit ~ loud)) ~ outln
(true || (unit ~ loud)) ~ outln
(true && (unit ~ loud)) ~ outln
false || true && false ~ outln

// 枝のブロックの let は、その枝だけで見える
let area: { s | s ~ match {
    0 => { let x: 1; let k: { y | x + y }; 10 ~ k }
    1 => { let x: 2; var acc: 0; 1..3 ~ for { i | acc: acc + i * x }; acc }
    n => { { y | y + n } }
} }
(0 ~ area) ~ outln
(1 ~ area) ~ outln
(5 ~ (7 ~ area)) ~ outln
// ブロックの中の型の宣言（名前で引く）
2 ~ match { v => { let L: [q@Int]; (v ~ L) ~ outln } }
// ブロックでも末尾呼び出し
let down: { n | n ~ match { 0 => { "done" }; _ => { let m: n - 1; m ~ down } } }
(100000 ~ down) ~ outln
// 早く抜ける return
let early: { x | x ~ match { 3 => { return "found" }; _ => unit }; "none" }
(3 ~ early) ~ outln
(4 ~ early) ~ outln

// コピー
let Box: [v@A!, tag@String]
let bx: (1, "t") ~ Box
(bx ~ [v: "s"]) ~ outln
let anyCopy: { r | r ~ [title: "dyn"] }
(r ~ anyCopy) ~ outln
r ~ [title: "a" + "b", n: r$n + 1] ~ outln
(0..<0 ~ collect) ~ outln
0 ~ repeat { "no" ~ outln }
let wrong: { x | x ~ R[n: 1] }
bx ~ wrong
