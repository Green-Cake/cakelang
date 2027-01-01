// 型引数のある型のメンバー: T! と Self は、その値の型引数になる（動きは変わらず、型検査だけが見る）
let needInt@Int -> Int: { n | n }
let needStr@String -> String: { s | s }

let d: #("a": 1, "b": 2)
((("c", 3) ~ d$put)#"c") ~ needInt ~ outln
(("a" ~ d$remove)$keys#0) ~ needStr ~ outln
((d$filter { k, v | v > 1 })$values#0) ~ needInt ~ outln
((d ~ d$merge)#"a") ~ needInt ~ outln
((("a", 0, { it + 1 }) ~ d$update)#"a") ~ needInt ~ outln
((d$mapValues { v | "v" + v })#"b") ~ needStr ~ outln
(("x" ~ d$get) ? 9) ~ needInt ~ outln
let s: #(1, 2, 3) ~ Set.of
((((1 ~ s$remove) ~ s$intersect) ~ s$minus)$items#0) ~ needInt ~ outln

let Cell: [v@T!] {
    let get@Self -> T!: { self | $v }
    let with@T! -> Self -> Self: { x, self | x ~ Self }
    let map@(T! -> R!) -> Self -> Cell<R!>: { f, self | ($v ~ f) ~ Cell }
    let of@T! -> Self: { x | x ~ Self }
    // 本体の中でも、違う型引数の値に使える
    let size@Self -> Int: { self | ((("n: " + $v) ~ Cell)$get)$length }
    let pick<Int>@Int -> Self -> T!: { i, self | $v }
    let pick<String>@String -> Self -> T!: { i, self | $v }
    // 中の namespace の T! は別のもの
    namespace In { let id@T! -> T!: { x | x } }
}
let c: 5 ~ Cell
(6 ~ c$with)$get ~ needInt ~ outln
(c$map { "s" + it })$get ~ needStr ~ outln
("x" ~ Cell.of)$get ~ needStr ~ outln
c$size ~ outln
("p" ~ c$pick) ~ needInt ~ outln
"id" ~ Cell.In.id ~ needStr ~ outln

// 親の型のメンバーと、後から足したメンバー
let Named: [w@T!, name@String] <- Cell[w] { let both@Self -> T!: { self | self$get } }
((7, "n") ~ Named)$both ~ needInt ~ outln
(8 ~ ((7, "n") ~ Named)$with)$get ~ needInt ~ outln
namespace Cell { let again@Self -> T!: { self | $v } }
c$again ~ needInt ~ outln

// 関数の中の値の T! は、その関数の T! を指す
let twice@(T! -> T!) -> T! -> T!: { f, x | var y@T!: x; y: y ~ f; y ~ f }
({ it + 1 }, 3) ~ twice ~ needInt ~ outln
