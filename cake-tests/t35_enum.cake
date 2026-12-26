// enum と match（Maybe は組み込み）
let Opt<T!>: enum {
    Some[value@T!] {
        let getValue: { value }
    }
    None
}
((5 ~ Opt.Some)$getValue) ~ outln

let v1: "hi!" ~ Maybe.Value
let v2: Maybe.Null
v1 ~ outln
v2 ~ outln
v1$value ~ outln

let Maybe.Value[got]: v1
got ~ outln

v1 ~ match {
    Maybe.Value[value] => value ~ outln
    Maybe.Null => "never!" ~ outln
}
v2 ~ match {
    Value[_] => "never!" ~ outln
    Null => "failed..." ~ outln
}

// 値として使う match（関数になる）
let describe: match {
    0 => "zero"
    1 => "one"
    n => "many"
}
(#(0, 1, 7) ~ collect ~ map { x | x ~ describe }) ~ outln
let apply: { f, x | x ~ f }
((describe, 1) ~ apply) ~ outln
"abc" ~ match { "abc" => "yes" ~ outln; _ => "no" ~ outln }

// 型注釈と、バリアントを返す関数
let safeDiv@Int -> Int -> Maybe<Int>: { a, b |
    (b = 0) ~ if { Maybe.Null } { (a / b) ~ Maybe.Value }
}
let show@Maybe<Int> -> String: match {
    Value[x] => "= " + x
    Null => "div by zero"
}
((10, 2) ~ safeDiv ~ show) ~ outln
((1, 0) ~ safeDiv ~ show) ~ outln

// 再帰する enum と、入れ子のパターン
let List<A!>: enum {
    Cons[head@A!, tail@List<A!>]
    Nil
}
let fromSeq: { xs |
    var acc: List.Nil
    xs$reverse ~ for { x | acc: (x, acc) ~ List.Cons }
    acc
}
let sum@List<Int> -> Int: { l |
    l ~ match {
        Cons[h, t] => h + (t ~ sum)
        Nil => 0
    }
}
(#(1, 2, 3, 4) ~ collect ~ fromSeq ~ sum) ~ outln
let second: match {
    List.Cons[_, List.Cons[x, _]] => x
    _ => -1
}
(#(5, 6, 7) ~ collect ~ fromSeq ~ second) ~ outln
((5, List.Nil) ~ List.Cons ~ second) ~ outln

// 末尾呼び出し（深い再帰でもスタックを使わない）
let count: { n, acc |
    n ~ match {
        0 => acc
        _ => (n - 1, acc + 1) ~ count
    }
}
((200000, 0) ~ count) ~ outln

// 受け取った名前を閉じ込める
let adders: #(1, 2, 3) ~ collect ~ map { i |
    (i ~ Maybe.Value) ~ match {
        Value[k] => { x | x + k }
        Null => { x | x }
    }
}
(adders ~ map { f | 10 ~ f }) ~ outln

// 型の分からない値: 網羅は実行時に検査する
let dyn: { x | x ~ match { Value[y] => y } }
(v1 ~ dyn) ~ outln
