// var の関数には、別の関数を代入できる
let inc@Int -> Int: { n | n + 1 }
var f: inc
1 ~ f ~ outln
f: { n | n * 10 }
2 ~ f ~ outln
let k: 5
f: { n | n + k }          // 外側の変数を使う関数
1 ~ f ~ outln
f: inc & inc              // 合成
1 ~ f ~ outln
let add@Int -> Int -> Int: { a, b | a + b }
f: 100 ~ add              // 途中までの適用
1 ~ f ~ outln
f: java.lang.Math.abs<Int>
-3 ~ f ~ outln

// 関数の中の var と、閉じ込めた var
let run2@Int -> Int: { n |
    var g: inc
    let change: { g: { x | x * 2 } }
    unit ~ change
    n ~ g
}
4 ~ run2 ~ outln
var action: { "はじめ" ~ outln }
unit ~ action
action: { "次" ~ outln }
unit ~ action

// 注釈のない動的な値でも、関数でないものは代入できない
let any@_: 3
f: any
