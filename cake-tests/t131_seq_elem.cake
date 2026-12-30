// Seq の要素の型: 書かなくても、値から決まる
let ints: (3, 1, 2) ~ seq
let words: #("apple", "fig", "kiwi")
let total@Seq<Int> -> Int: { xs | xs$sum }
let longest@Seq<String> -> Int: { xs | (xs$map { s | s$length })$max ? 0 }
(ints ~ total, words ~ longest) ~ seq ~ outln

// $ の関数を続けても残る
let lens@Seq<Int>: ({ n | n > 3 } ~ (words$map { w | w$length })$filter)$sort
lens ~ outln
let firstLen@Int: (words#0)$length
firstLen ~ outln
let up@Seq<String>: { w | w$toUpperCase } ~ words$map ~ collect
up ~ outln
let twice@Seq<Int>: { x | (x, x) ~ seq } ~ ints$flatMap
twice ~ outln
let pairs@Seq<Seq<Int>>: 2 ~ ints$chunked
pairs ~ outln
let more@Seq<Int>: (9 ~ ints) + 8
more ~ outln
let chars@Seq<String>: "abc"$chars
chars ~ outln
let squares@Seq<Int>: (1..4)$map { i | i * i }
squares ~ outln
let made@Seq<String>: { i | i < 3 ~ if { "n" + i } } ~ produce
made ~ outln
let (a, b, _rest): ints
let sum@Int: a + b + rest$size
sum ~ outln
let next@_ -> Int?: ints$iterator
(unit ~ next) ~ outln

// 要素がバリアントなら enum、継承した型なら共通の親
let Shape: enum {
    Circle[r@Double]
    Dot
}
let area@Seq<Shape> -> Double: { ss | (0.0, { acc@Double, s@Shape | acc + (s ~ match { Circle[r] => r * r * 3.0; Dot => 0.0 }) }) ~ ss$fold }
#(1.0 ~ Shape.Circle, Shape.Dot) ~ area ~ outln
((#(1.0, 2.0)$map { r | r ~ Shape.Circle }) + Shape.Dot) ~ area ~ outln
let maybes@Seq<Int?>: #(1 ~ Maybe.Value, Maybe.Null)
(maybes$map { m | m ? 0 }) ~ total ~ outln
let Animal: [name@String] { let hello: { self | "I am " + $name } }
let Dog: [name@String, age@Int] <- Animal[name]
let Cat: [name@String] <- Animal[name]
let greetAll@Seq<Animal> -> Seq<String>: { xs | xs$map { x | x$hello } }
(#(("pochi", 3) ~ Dog, "tama" ~ Cat) ~ greetAll) ~ outln
(#(("pochi", 3) ~ Dog) ~ greetAll) ~ outln

// 型の違う値を並べると、要素の型は決まらない
let mixed: #(1, "a", 2.5)
mixed + unit ~ outln
let any@Seq: ints
any + "a" ~ outln

// 自分の型を Seq にするときも、要素の型を書ける
let CountDown: [from@Int] {
    @Seq<Int> {
        impl let iterator: { self |
            var n: $from
            { n > 0 ~ if { n: n - 1; (n + 1) ~ Maybe.Value } { Maybe.Null } }
        }
    }
}
let c: 3 ~ CountDown
c ~ total ~ outln
let c2@Seq<Int>: c$map { x | x * 2 }
c2 ~ outln
let Box: [items@Seq<String>]
(up ~ Box)$items#1 ~ outln

// 要素の型を型引数にした、自分の型
let Bag: [items@Seq<A!>] {
    @Seq<A!> { impl let iterator: { self | $items$iterator } }
}
let bag: ints ~ Bag
bag ~ total ~ outln
let biggest@Int?: bag$max
biggest ~ outln
