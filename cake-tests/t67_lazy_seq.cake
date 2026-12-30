// map や filter は、使うときに計算し、使うたびに計算し直す
let say: { x | ("計算 " + x) ~ outln; x * 10 }
let xs: (1, 2, 3) ~ seq
let ys: say ~ xs$map
"まだ計算しない" ~ outln
ys$size ~ outln          // 大きさは計算しなくても分かる
ys#1 ~ outln             // その要素だけ
({ y | y > 10 } ~ ys$find) ~ outln
ys$sum ~ outln
let zs: ys ~ collect     // ここで計算する
zs$sum ~ outln
// 切り出しても、要らない要素は計算しない
(1 ~ (say ~ xs$map)$drop) ~ outln
let (a, _rest): say ~ xs$map
a ~ outln
rest$size ~ outln
// つなげても1つずつ流れる
({ x | x ~ outln; x > 3 } ~ ((1..100000000)$map { x | x * 3 })$filter)$first ~ outln

// 足しても元は変わらない。同じ Seq から枝分かれもできる
let b0: (1, 2) ~ seq
let b1: 3 ~ b0$append
let b2: 4 ~ b1$append
let b3: 5 ~ b1$append
b0 ~ outln
b1 ~ outln
b2 ~ outln
b3 ~ outln
(0 ~ b2$prepend) ~ outln
(b3 ~ b2$concat) ~ outln
(6 ~ (b3 ~ b2$concat)) ~ outln
let mixed@Seq: b0          // 要素の型を決めない
("a" + mixed + "b") ~ outln
((1, 9) ~ b2$set) ~ outln
(1 ~ b2$removeAt) ~ outln
b2$reverse ~ outln
(1 ~ (2 ~ b2$take)$drop) ~ outln
(2 ~ b2$takeLast) ~ outln
(1 ~ b2$dropLast) ~ outln
b2$sortDesc ~ outln
(2 ~ b2$chunked) ~ outln
(b3 ~ b2$zip) ~ outln
({ x | (x, x) ~ seq } ~ b0$flatMap) ~ outln
((1, 1, 2) ~ seq)$distinct ~ outln
((b2, Seq) ~ is, (ys, Seq) ~ is, (1..2, Seq) ~ is, ("ab", Seq) ~ is) ~ seq ~ outln

// 1つずつ足す、待ち行列、積み重ね
var q: seq
100000 ~ repeat { i | q: i ~ q }
q$size ~ outln
q#99999 ~ outln
var fifo: (0, 1) ~ seq
100000 ~ repeat { i | fifo: 1 ~ (i ~ fifo)$drop }
fifo ~ outln
var st: seq
50000 ~ repeat { i | st: i ~ st; st: i ~ st; st: 1 ~ st$dropLast }
(st$size, st$sum) ~ seq ~ outln
var pre: seq
50000 ~ repeat { i | pre: i ~ pre$prepend; pre: i ~ pre }
(pre$first, pre$last, pre$size) ~ seq ~ outln
var cat: seq
50000 ~ repeat { i | cat: (i, i + 1) ~ seq ~ cat$concat }
(cat$size, cat#777, cat$sum) ~ seq ~ outln
var st2: q
5000 ~ repeat { i | st2: (i, 0 - i) ~ st2$set }
(st2#4999, st2#5000, q#4999) ~ seq ~ outln
5 ~ b0$removeAt
