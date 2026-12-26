// 自分のレコードを Seq にする: iterator だけを書けば、残りの関数が使える
let CountDown: [from@Int] {
    @Seq {
        impl let iterator: { self |
            var n: $from
            {
                n > 0 ~ if {
                    n: n - 1
                    (n + 1) ~ Maybe.Value
                } { Maybe.Null }
            }
        }
    }
    let twice: { self | self$map { x | x * 2 } }
}
let c: 4 ~ CountDown
c ~ outln
c$size ~ outln
c$from ~ outln
c$twice ~ outln
({ x | x > 2 } ~ c$filter) ~ outln
c ~ for { x | x ~ out }
unit ~ outln
c#1 ~ outln
(9 ~ c) ~ outln
(c + 7) ~ outln
(c ~ ((0, 0) ~ seq)$concat) ~ outln
(c, Seq) ~ is ~ outln
let total: { xs@Seq<Int> | xs$sum }
(c ~ total) ~ outln
(((1, 2) ~ seq) ~ total) ~ outln
let R: [items@Seq]
(c ~ R)$items ~ outln
let kind<Seq>: { s | "並び" }
let kind<Int>: { n | "数" }
(c ~ kind, 1 ~ kind, #(1, 2) ~ kind) ~ seq ~ outln
c ~ [from: 2] ~ collect ~ outln

// 終わりのない並び
let Naturals: [start@Int] {
    @Seq {
        impl let iterator: { self |
            var n: $start - 1
            { n: n + 1; n ~ Maybe.Value }
        }
    }
}
let ns: 1 ~ Naturals
(5 ~ ns$take) ~ outln
({ x | x * x > 50 } ~ ns$find) ~ outln
(3 ~ (({ x | x % 7 = 0 } ~ ns$filter)$map { x | x + 0.5 })$take) ~ outln
let (one, two, _more): 0 ~ (1 ~ ns$drop)$drop
(one, two, more$first) ~ seq ~ outln

// 既定の実装を自分のものに変える、フィールドで実装する
let Repeated: [value@_, times@Int] {
    @Seq {
        impl let iterator: { self |
            var k: 0
            { k < $times ~ if { k: k + 1; $value ~ Maybe.Value } { Maybe.Null } }
        }
        impl let size: { self | $times }
    }
}
let r: ("x", 3) ~ Repeated
r$size ~ outln
("-" ~ r$join) ~ outln

// 1つずつ取り出す
let it: ((1, 2) ~ seq)$iterator
(unit ~ it) ~ outln
(unit ~ it) ~ outln
(unit ~ it) ~ outln

// あとから足した関数も使える
namespace Seq { let second: { self | self#1 } }
c$second ~ outln
((5, 6) ~ seq)$second ~ outln

