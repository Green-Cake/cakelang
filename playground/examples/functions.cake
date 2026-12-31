// { 引数 | 本体 } が関数です。@ のあとに型を書きます（省略もできます）。
let add@Int -> Int -> Int: { a, b | a + b }
(1, 2) ~ add ~ outln

// 途中まで渡すと、残りを待つ関数になります。
let add10: 10 ~ add
5 ~ add10 ~ outln

// & は関数の合成です。
let square@Int -> Int: { n | n * n }
let f: add10 & square
2 ~ f ~ outln

// 再帰。最後に自分を呼ぶ形なら、何回続けてもかまいません。
let gcd@Int -> Int -> Int: { a, b | b = 0 ~ if { a } { (b, a % b) ~ gcd } }
(1071, 462) ~ gcd ~ outln

// 引数の型で選ぶオーバーロード
let kind<Int>: { x | "整数" }
let kind<String>: { x | "文字列" }
1 ~ kind ~ outln
"a" ~ kind ~ outln
