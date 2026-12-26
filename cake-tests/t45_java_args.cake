("ff", 16) ~ java.lang.Integer.parseInt ~ outln
(1, 2.5) ~ java.lang.Math.max ~ outln
(9 ~ java.lang.Math.sqrt) ~ outln
(1, 3) ~ "hello"$substring ~ outln
(1 ~ "hello"$substring) ~ outln
("a b c" ~ { s | " " ~ s$split }) ~ collect ~ outln
let arr: "," ~ "x,y,z"$split
arr$size ~ outln
arr#1 ~ outln
(arr$map { x | x + "!" }) ~ outln
arr ~ for { x | x ~ outln }
let font: ("Dialog", 0, 12) ~ java.awt.Font<String, Int, Int>
(18.5 ~ font$deriveFont)$getSize2D ~ outln
((2.5, 1, 1) ~ java.awt.BasicStroke<java.lang.Float, Int, Int>)$getLineWidth ~ outln
(-2.5 ~ java.lang.Math.round) ~ outln
(2.5 ~ round) ~ outln
((10.0, 3) ~ java.lang.Math.pow) ~ outln

// 型の分からない引数でも、引数の数で選ぶ
let sub: { a, b, s | (a, b) ~ s$substring }
((1, 3, "hello") ~ sub) ~ outln
let parse: { s, r | (s, r) ~ java.lang.Integer.parseInt }
(("zz", 36) ~ parse) ~ outln
let sq: { x | x ~ java.lang.Math.sqrt }
(16 ~ sq) ~ outln
// Long や float を取るもの
(5 ~ java.lang.Long.toBinaryString) ~ outln
(1 ~ java.lang.Float.floatToIntBits) ~ outln
let m: java.lang.Math.max
((3, 4) ~ m) ~ outln
// 配列
let bytes: "AB"$getBytes
bytes$size ~ outln
(bytes#0 + 1) ~ outln
bytes ~ for { b | b ~ outln }
(bytes ~ collect) ~ outln
(0..3)$size ~ outln
let xs@Seq: "," ~ "p,q"$split
xs ~ outln
