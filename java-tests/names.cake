// 名前がぶつかる場合、オーバーロード、Unit、入れ子の型、同梱のライブラリ
use `matrix`
let Names: [size@Int, get@String, class@Int] {
    let toString: { self | "mine" }
    let Inner: [v@Int] { let up: { self | $v + 1 } }
    let inner: { self | $size ~ Inner }
}
let Vec: [x@Double, y@Double] {
    @Add { impl let add: { o, self | ($x + o$x, $y + o$y) ~ Self } }
    @Neg { impl let neg: { self | (-$x, -$y) ~ Self } }
}
let Tree<T!>: enum { Leaf; Node[left@Tree<T!>, value@T!, right@Tree<T!>] }
let depth@Tree<T!> -> Int: { t | t ~ match {
    Leaf => 0
    Node[l, _, r] => { let a: l ~ depth; let b: r ~ depth; (a > b) ~ if { a + 1 } { b + 1 } } ~ do
} }
let identity@Int -> Matrix: { n | n ~ Matrix.identity }
let maybes: #(1 ~ Maybe.Value, Maybe.Null)
let fns: #({ x@Int | x + 1 })
let names: 1
let 合計@Seq<Int> -> Int: { xs | xs$sum }
let Zero: [] <- Vec[0.0, 0.0]
let compare: [n@Int] { @java.lang.Comparable<Int> { impl let compareTo: { o, self | $n - o } } }
