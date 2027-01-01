// 末尾呼び出しで抜けた関数あての return と、長い繰り返し（抜けた関数のスコープを溜めない）
// call が末尾で呼ばれるので、return のときには outer はもう抜けている
let relay: { inline f | let r: unit ~ f; "戻らない" }
let call: { inline f | f ~ relay }
let outer: { n | { return "outer " + n } ~ call }
5 ~ outer ~ outln
(5 ~ outer) + "!" ~ outln

// 抜けた後の長い繰り返しの終わりで、最初の関数から戻る
let count: { n, inline stop | n = 0 ~ if { unit ~ stop; "終わり" } { (n - 1, stop) ~ count } }
let start: { n | (n, { return "戻った" }) ~ count }
300000 ~ start ~ outln
(3, { unit }) ~ count ~ outln
