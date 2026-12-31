// .* のクラスより、組み込み・自分の宣言・use したファイルの名前が優先
use java.awt.*
use java.util.*
use java.lang.*
use `lib/shapes`

let Frame: [w@Int]
(3 ~ Frame)$w ~ outln
((1, 2, 3) ~ Point)$z ~ outln
Panel.name ~ outln
let s@String: "abc"
s$length ~ outln
let xs@Seq<Int>: (1, 2) ~ seq
xs$sum ~ outln
(1, Double) ~ is ~ outln
let m@Dict<Int, Int>: #(1: 2)
(m#1) ~ outln
let v: 5 ~ Maybe.Value
(v ? 0) ~ outln
((3, 7) ~ Math.max) ~ outln
Integer.MAX_VALUE ~ outln
((unit ~ Random<>), Random) ~ is ~ outln
// 注釈や文字列の中の let は関係ない: let Dimension: 1
"let Color: 1" ~ outln
((4, 5) ~ Dimension)$getWidth ~ outln
Color.BLUE$getBlue ~ outln
