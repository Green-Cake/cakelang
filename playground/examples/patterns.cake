// match は、レコード、列（Seq）、表（Dict）の形でも分けられます。
let Person: [name@String, age@Int, city@String]

// パターンの後の | に続けて、条件を書けます。
let greet@Person -> String: match {
    Person["Ann", _, _]             => "おかえり、Ann"
    Person[age: a, name: n] | a < 18 => n + " さん、入場は無料です"
    Person[city: "東京", name: n]     => "東京の " + n + " さん、こんにちは"
    Person[name: n]                 => "ようこそ、" + n + " さん"
}
let people: #(("Ann", 30, "大阪") ~ Person, ("Bob", 12, "東京") ~ Person, ("Eve", 40, "東京") ~ Person, ("Dan", 50, "京都") ~ Person)
people ~ for { p | p ~ greet ~ outln }

// _rest は、残りの要素を rest という名前で受け取ります。
let sum@Seq<Int> -> Int: match {
    #()         => 0
    #(x, _rest) => x + (rest ~ sum)
}
#(1, 2, 3, 4) ~ sum ~ outln

// Dict は、書いたキーだけを見ます。
let area@Dict<String, Double> -> Double: match {
    #("w": w, "h": h) => w * h
    #("r": r)         => r * r * 3.14
    _                 => 0.0
}
#("w": 3.0, "h": 4.0, "x": 1.0) ~ area ~ outln
#("r": 2.0) ~ area ~ outln
