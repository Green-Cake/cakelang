// #(…) にも Seq の関数が使える
#(3, 1, 2)$max ~ outln
#(3, 1, 2)$sort ~ outln
({ x | x * 2 } ~ #(3, 1, 2)$map) ~ outln
#(1, 2)$size ~ outln
#(5)$first ~ outln
#()$isEmpty ~ outln
#("a", "b")#1 ~ outln
let xs: #(1, 2, 3)
xs$sum ~ outln
(", " ~ xs$join) ~ outln
({ a, b | a + b } ~ xs$reduce) ~ outln
(xs ~ collect ~ { ys@Seq | ys$size }) ~ outln
let R: [items@Seq]
(xs ~ R)$items ~ outln
// 必要なところまでだけ計算する
let say: { x | ("計算 " + x) ~ outln; x }
let lz: #(1 ~ say, 2 ~ say, 3 ~ say)
({ x | x > 1 } ~ lz$find) ~ outln
lz$first ~ outln
(2 ~ lz$take) ~ outln
(1..5)#2 ~ outln
({ x | x > 3 } ~ (1..5)$find) ~ outln
