// match: 条件、レコード、Seq、Dict のパターン
let Person: [name@String, age@Int, city@String]
let kind@Int -> String: match {
    0 => "ゼロ"
    x | x < 0 => "負"
    x | x = 7 || x = 8 => "7か8"
    x | x >= 100 && x <= 200 => "大きい"
    _ => "ふつう"
}
#(0, -3, 7, 150, 5)$map { n | n ~ kind } ~ outln
let who@Person -> String: match {
    Person["Ann", age, _] => "Ann " + age
    Person[city: "東京", age: a] | a >= 20 => "東京の大人"
    Person[city: "東京"] => "東京の子ども"
    Person[age: a, name: n] => n + a
}
#(("Ann", 3, "x") ~ Person, ("Bob", 30, "東京") ~ Person, ("Cat", 3, "東京") ~ Person, ("Dan", 4, "y") ~ Person) ~ for { p | p ~ who ~ outln }
// Seq
let sum@Seq<Int> -> Int: match { #() => 0; #(h, _t) => h + (t ~ sum) }
#(1, 2, 3) ~ sum ~ outln
let ends@Seq<Int> -> String: match {
    #() => "空"
    #(x) => "1つ " + x
    #(1, _mid, z) => "1から " + z + " 間は " + mid$size
    #(_a, 9) => "9で終わる " + a$size
    #(_, b, _r) => "2番目 " + b
}
#(#(), #(5), #(1, 2, 3), #(1, 4), #(3, 3, 9), #(4, 5, 6)) ~ for { x | x ~ ends ~ outln }
// 終わりのない列
let Naturals: [start@Int] {
    @Seq { impl let iterator: { self |
        var i: self$start - 1
        { u | i: i + 1; i ~ Maybe.Value }
    } }
}
1 ~ Naturals ~ match { #(a, b, _r) => a + b; _ => 0 } ~ outln
// Dict
let area@Dict<String, Double> -> Double: match {
    #("w": w, "h": h) => w * h
    #("r": r) | r > 0.0 => r * r * 3.0
    _ => -1.0
}
(#("h": 2.0, "w": 3.0, "z": 0.0) ~ area, #("r": 2.0) ~ area, #("r": 0.0) ~ area, #("q": 1.0) ~ area) ~ seq ~ outln
#(1: "a", 2: "b") ~ match { #(2: x) => x; _ => "なし" } ~ outln
// 入れ子
let Shape: enum { Circle[at@Person, r@Int]; Poly[ps@Seq<Int>]; Dot }
let f@Shape -> String: match {
    Circle[Person[n, _, _], 0] => n
    Circle[r: r] => "円" + r
    Poly[#()] => "空の多角形"
    Poly[#(a, _rest)] => "多角形" + a + rest$size
    Dot => "点"
}
let ann: ("Ann", 3, "x") ~ Person
#((ann, 0) ~ Shape.Circle, (ann, 5) ~ Shape.Circle, #() ~ Shape.Poly, #(7, 8, 9) ~ Shape.Poly, Shape.Dot) ~ for { s | s ~ f ~ outln }
// 継承
let Animal: [age@Int]
let Dog: [age@Int, name@String] <- Animal[age]
let Cat: [name@String] <- Animal[1]
let say@Animal -> String: match { Dog[a, n] => n + a; Cat[name: n, age: a] => "猫" + n + a; Animal[a] => "" + a }
let as@Seq<Animal>: #((3, "ポチ") ~ Dog, "タマ" ~ Cat, 9 ~ Animal)
as ~ for { a | a ~ say ~ outln }
// let
let Person[nm, _, city]: ann
let #(x1, _xs): #(1, 2, 3)
let #("k": kk): #("k": 5, "m": 6)
let Person[age: ag]: ann
(nm, city, x1, xs ~ collect, kk, ag) ~ seq ~ outln
// 動的な型
let g: { v@_ | v ~ match {
    Person[n, _, _] => "人 " + n
    Circle[r: r] => "円 " + r
    #(a, _b) => "列 " + a
    #("k": v2) => "Dict " + v2
    "s" => "文字列"
    n | (n, Int) ~ is => "数 " + n
    _ => "?"
} }
#(ann, (ann, 5) ~ Shape.Circle, #(1), #("k": 1), "s", 4, 1.5) ~ for { v | v ~ g ~ outln }
// 絞り込み
let h@Animal -> String: match { d | ((d, Dog) ~ is) && d$name$length > 1 => d$name; _ => "ほか" }
as ~ for { a | a ~ h ~ outln }
let n: 5
{ k | k ~ match { m | m > n => "大"; m => "小" + m } } ~ { q | (6 ~ q, 3 ~ q) ~ seq ~ outln }
true ~ match { true => 1; false => 0 } ~ outln
(3 ~ Maybe.Value) ~ match { Value[x] | x > 5 => "a"; Value[x] => "b" + x; Null => "c" } ~ outln
