// Dict と Set
let ages: #("Ann": 30, "Bob": 25)
ages ~ outln
ages#"Ann" + 1 ~ outln
("Eve" ~ ages$get) ? 0 ~ outln
("Eve", 41) ~ ages$put ~ outln
"Ann" ~ ages$remove ~ outln
{ k, v | k + v } ~ ages$map ~ outln
let g: #("a", "bb", "c", "dd", "eee")$groupBy { w | w$length }
g ~ outln
g#1 ~ outln
g$each { k, ws | (k + ":" + ws$size) ~ outln }
#(1, 1, 2)$countBy { x | x } ~ outln
let s: #(3, 1, 3) ~ Set.of
s ~ outln
(3 ~ s$has, 9 ~ s$has, s$size) ~ seq ~ outln
s$map { x | x * 2 } ~ outln
(s ~ (#(1, 5) ~ Set.of)$union, s ~ (#(1, 5) ~ Set.of)$intersect) ~ seq ~ outln
(#("a": 1, "b": 2) = #("b": 2, "a": 1)) ~ outln
#(1) ~ outln
#() ~ outln
{ ages#"Zed" } ~ try ~ outln
let d@Dict<String, Int>: #("x": 1) + #("y": 2)
d ~ outln

(#(1, 2) ~ Set.of) + (#(2, 3) ~ Set.of) - (#(1) ~ Set.of) ~ outln
("n", 0, { n | n + 1 }) ~ d$update ~ outln
{ k, v | v > 1 } ~ d$filter ~ outln
(#(1, 2) ~ Set.of)$filter { x | x > 1 } ~ outln
let m: #((1, 2) ~ seq: "p")
m#(#(1, 2)) ~ outln
d$toJava ~ Dict.of ~ outln
#("a": 1, "b": "z") ~ outln
let total: { k, v | v } ~ d$map
total$sum + 1 ~ outln
(d, Dict) ~ is ~ outln
// 入れた順に並び、同じキーは値だけ替わる。ハッシュが同じでも別のキー（"Aa" と "BB"）
let o: #("b": 1, "a": 2, "Aa": 3, "BB": 4)
("b", 9) ~ o$put ~ outln
("Aa" ~ o$remove)$keys ~ outln
("BB" ~ o$get) ? 0 ~ outln
#("x": 1, "y": 2) = #("y": 2, "x": 1) ~ outln
#("x": 1) = #("x": 2) ~ outln
#("x": 1, "y": 2)$hash = #("y": 2, "x": 1)$hash ~ outln
// Dict をキーにする
let nest: #(#("k": 1): "dict", #(1, 2) ~ Set.of: "set")
nest##("k": 1) ~ outln
nest#(#(2, 1) ~ Set.of) ~ outln
// 大きな Dict
var big@Dict<Int, Int>: unit ~ Dict.empty
0..<2000 ~ for { i | big: (i, i * i) ~ big$put }
0..<2000 ~ for { i | i % 2 = 0 ~ if { big: i ~ big$remove; unit } }
(big$size, 1999 ~ big$has, 1998 ~ big$has, big#999, big$keys$sum) ~ seq ~ outln
// 自分の型に # を付ける
let Grid: [cells@Seq<Int>, w@Int] { @At<Seq<Int>, Int> { impl let at: { p, self | $cells#((p#1) * $w + (p#0)) } } }
let grid: (#(1, 2, 3, 4), 2) ~ Grid
(grid##(1, 1)) + 1 ~ outln
