// いろいろな場所での継承
namespace Geo {
    let P: [x@Int, y@Int] {
        let len: { self | $x + $y }
        let name: { self | "P" }
        let describe: { self | self$name + self$len }
    }
    let Q: [x@Int] <- P[x, 0] { impl let name: { self | "Q" } }
}
let R: [x@Int, tag@String] <- Geo.P[x, x] {
    impl let name: { self | $tag + super$name }
    // 内側の関数の中の super
    let names: { self | (1, 2) ~ seq ~ map { i | i + super$name + self$name } }
    let ifs: { self | $x > 1 ~ if { super$name } { self$name } }
}
(4 ~ Geo.Q)$describe ~ outln
let r: (2, "r") ~ R
r$describe ~ outln
r$names ~ outln
r$ifs ~ outln
((1, "z") ~ R)$ifs ~ outln

// 関数の中で定義した型
let make: { k@Int, name@String |
    let Base: [n@Int] { let show: { self | name + $n + ":" + k } }
    let Sub: [m@Int] <- Base[m + k] { impl let show: { self | "<" + super$show + ">" } }
    k ~ Sub
}
((3, "a") ~ make)$show ~ outln
((4, "b") ~ make)$show ~ outln

// @Seq を実装した親
let Range: [from@Int, to@Int] {
    @Seq { impl let iterator: { self |
        var i: $from
        { i < $to ~ if { i: i + 1; (i - 1) ~ Maybe.Value } { Maybe.Null } }
    } }
}
let Upto: [n@Int] <- Range[0, n] {
    let total: { self | self$sum }
}
(4 ~ Upto) ~ for { x | x ~ outln }
({ x | x * 2 } ~ (3 ~ Upto)$map) ~ collect ~ outln
(5 ~ Upto)$total ~ outln

// self を受け取らない trait のメンバー
let Sized: trait { let size@Int; let big: { self | self$size > 5 } }
let S1: [q@Int] { @Sized { impl let size: 3 } }
let S2: [] <- S1[1] { impl let size: 9 }
(1 ~ S1)$big ~ outln
(unit ~ S2)$big ~ outln
(unit ~ S2)$size ~ outln

// フィールドで trait のメンバーを実装した親
let HasName: trait { let name@Self -> String; let hi: { self | "hi " + self$name } }
let N1: [impl<HasName> name@String]
let N2: [a@String] <- N1[a + "?"]
("bob" ~ N2)$hi ~ outln
let hi@HasName -> String: { h | h$hi }
"bob" ~ N2 ~ hi ~ outln

// 型を書いた上書き、親の型を返す関数の上書き
let Shape: [] <- java.lang.Object[] {
    let grow@Self -> Shape: { self | self }
    let id@Self -> Int: { self | 0 }
}
let Circle: [r@Int] <- Shape[] {
    impl let grow@Self -> Circle: { self | ($r + 1) ~ Circle }
    impl let id@Self -> Int: { self | $r }
}
(((1 ~ Circle)$grow)$grow)$r ~ outln
let grown@Shape -> Int: { s | s$grow$id }
5 ~ Circle ~ grown ~ outln

// 親の型の Seq、if の両方の枝
let mix: (1 ~ Circle, unit ~ Shape) ~ seq
mix ~ for { s | s$id ~ outln }
let pick: { b@Bool | b ~ if { 1 ~ Circle } { unit ~ Shape } }
(true ~ pick)$id ~ outln
