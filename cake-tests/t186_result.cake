// Result<T>: 成功した値（Value）か、起きた例外（Error）。try と、戻り値の型 Result<T> で例外を受け止める
{ 3 * 4 } ~ try ~ outln
{ 1 / 0 } ~ try ~ outln
(({ 1 / 0 } ~ try) ? 7) + 1 ~ outln
{ "だめ" ~ panic } ~ try ~ outln

let ratio@Int -> Int -> Result<Int>: { a, b | a / b }
((6, 2) ~ ratio, (6, 0) ~ ratio) ~ seq ~ outln
let show@Result<Int> -> String: match { Value[v] => "値 " + v; Error[e] => "失敗 " + e$getMessage }
((6, 2) ~ ratio ~ show, (6, 0) ~ ratio ~ show, 5 ~ show) ~ seq ~ outln

// 途中の return と、match で書いた関数
let check@Int -> Result<Int>: { n | n < 0 ~ if { return -1 }; n > 9 ~ if { "大きい" ~ panic }; n }
(-5 ~ check, 3 ~ check, 10 ~ check) ~ seq ~ outln
let pick@Int -> Result<Int>: match { 0 => 1 / 0; 1 => 10; n => n ~ check }
(0 ~ pick, 1 ~ pick, 50 ~ pick) ~ seq ~ outln

// 末尾呼び出しの先で起きた例外も受け止める。深く呼び合ってもよい
let down: { n@Int | n = 0 ~ if { 1 / 0 } { n - 1 ~ down2 } }
let down2: { n@Int | n = 0 ~ if { 1 / 0 } { n - 1 ~ down } }
let start@Int -> Result<Int>: { n | n ~ down }
100001 ~ start ~ outln
let even@Int -> Result<Bool>: { n | n = 0 ~ if { true } { n - 1 ~ odd } }
let odd@Int -> Result<Bool>: { n | n = 0 ~ if { false } { n - 1 ~ even } }
100000 ~ even ~ outln

// return は受け止めない
let g@Int -> Int: { n | let r: { n > 3 ~ if { return 100 }; n } ~ try; (r ? 0) + 1 }
(1 ~ g, 9 ~ g) ~ seq ~ outln

// 自動で包む。二重には包まない
let d@Result<Double>: 3
d ~ outln
let nested@Int -> Result<Int?>: { n | n > 0 ~ if { n } }
(1 ~ nested, 0 ~ nested) ~ seq ~ outln
{ { 1 / 0 } ~ try } ~ try ~ outln
({ 1 } ~ try) = ({ 1 } ~ try) ~ outln
