// Java から使う例。shop.java が使い、出力を shop.txt と比べる
let Priced: trait {
    let price@Self -> Int
    let label@Self -> String: { self | "¥" + self$price }
    let cheaper@Self -> Self -> Self
    let rate@Double
}
let Item: [name@String, cost@Int, tags@Seq<String>] {
    @Priced {
        impl let price: { self | $cost * 2 }
        impl let cheaper: { o, self | (o$price < self$price) ~ if { o } { self } }
        impl let rate: 0.1
    }
    @Eq { impl let eq: { o, self | $name = o$name } }
    @Hash { impl let hash: { self | $name$hashCode } }
    let discount@Int -> Self -> Int: { percent, self | $cost - $cost * percent / 100 }
    let of@String -> Self: { s | (s, 1, seq) ~ Self }
    let tagged@String -> Self -> Self: { t, self | ($name, $cost, $tags + t) ~ Self }
    let default: "none"
}
// 継承: 自分のフィールドだけを渡す
let Sale: [name@String, off@Int] <- Item[name, off * 10, #("sale")] {
    impl let price: { self | $cost - $off }
}

let Shape: enum {
    Circle[r@Double] { impl let corners: 0 }
    Rect[w@Double, h@Double] { impl let corners: 4; impl let title: { self | "rect " + super$title } }
    Empty { impl let corners: 0 }
    let corners@Int
    let title@Self -> String: { self | "corners: " + self$corners }
    let grow@Double -> Self -> Self: { k, self | self ~ match { Circle[r] => (r * k) ~ Self.Circle; Rect[w, h] => (w * k, h * k) ~ Self.Rect; Empty => self } }
    let unitCircle: 1.0 ~ Self.Circle
    @Priced {
        impl let price: { self | self$corners * 10 }
        impl let cheaper: { o, self | (o$price < self$price) ~ if { o } { self } }
        impl let rate: 0.5
    }
    @java.lang.Runnable { impl let run: { self | ("run " + self$title) ~ outln } }
}
let area@Shape -> Double: { s | s ~ match {
    Circle[r] => 3.0 * r * r
    Rect[w, h] => w * h
    Empty => 0.0
} }
let Opt<T!>: enum { Some[value@T!]; None }

let Task: [n@Int] { @java.lang.Runnable { impl let run: { self | ("run " + $n) ~ outln } } }
let Bag: [name@String] <- java.util.ArrayList[] { let hello@Self -> String: { self | $name + self$size } }
let Pair: [first@A!, second@B!] {
    let swap: { self | ($second, $first) ~ Pair }
}
let Source<T!>: trait { let get@Self -> T! }
let Const: [v@Int] { @Source<Int> { impl let get: { self | $v } } }

let add@Int -> Int -> Int: { a, b | a + b }
let id@T! -> T!: { x | x }
let names@Seq<Item> -> Seq<String>: { xs | xs$map { x | x$name } }
let find@String -> Seq<Item> -> Item?: { n, xs | xs$find { x | x$name = n } }
let orZero@Int? -> Int: { x | x ? 0 }
let twice@(Int -> Int) -> Int -> Int: { f, x | (x ~ f) ~ f }
let adder@Int -> (Int -> Int): { a | { b | a + b } }
let hello@Unit -> String: { u | "hello" }
let show@String -> Unit: { s | s ~ outln }
let fail@Int -> Int: { n | panic { "だめ: " + n } }
let long@Long -> Long: { x | x + 1 }
let kind<Int>: { x@Int | "Int" }
let kind<String>: { x@String | "String" }
let total: (1, 2) ~ add
var count: 0
let tick@Unit -> Unit: { u | count: count + 1; unit }
namespace Util {
    let half@Double -> Double: { x | x / 2.0 }
    let Point: [x@Int, y@Int]
    let origin: (0, 0) ~ Point
    let Corner: [z@Int] <- Point[z, z] { let sum@Self -> Int: { self | $x + $y } }
    let Mark: enum { At[p@Point]; Off }
    // 入れ子の namespace は、入れ子のパッケージになる
    namespace Deep.Down { let far@Point -> Int: { p | p$x + total } }
}
// 同じ namespace には足していける
namespace Util { let double@Int -> Int: { n | n * 2 } }
// 予約語、同じ名前の型、同じつづりの型
namespace Default { let Default: [v@Int]; let one: 1 ~ Default }
let lower: [n@Int]
namespace Lower { let Inner: [n@Int] { let up: { self | ($n + 1) ~ lower } } }
"loaded" ~ outln
// Result<T> は、Java では T を返し、失敗なら例外を投げる
let parsePrice@String -> Result<Int>: { s | s ~ java.lang.Integer.parseInt }
// Dict は Map、Set は java.util.Set になる
let Stock: [counts@Dict<String, Int>, tags@Set<String>]
let addAll@Dict<String, Int> -> Dict<String, Int>: { d | d + #("ほか": d$size) }
let lengths@Seq<String> -> Dict<Int, Seq<String>>: { xs | xs$groupBy { x | x$length } }
let uniq@Seq<Int> -> Set<Int>: { xs | xs ~ Set.of }
let checkStock@Int -> Result<Unit>: { n | n < 0 ~ if { "在庫がありません" ~ panic }; unit }
// @Ord を実装した型は、java.lang.Comparable になる
let Rank: [n@Int] { @Ord { impl let compare: { o, self | $n - o$n } } }
