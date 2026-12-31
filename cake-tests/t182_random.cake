// random ライブラリ: 同じ種なら同じ結果
use `random`
let r: 7 ~ Random.of
(r$value = r$value, r$value = r$next$value) ~ seq ~ outln
(r$value, r$next$value, r$normal) ~ seq ~ outln
(6, 1, 6) ~ r$ints ~ outln
let xs: 100000 ~ r$values
(xs$mean ? 0.0) ~ outln
let ns: 100000 ~ r$normals
((ns$mean ? 0.0), (ns$map { x | x * x })$mean ? 0.0) ~ seq ~ outln
#("a", "b", "c", "d") ~ r$shuffle ~ outln
(2, #("a", "b", "c", "d")) ~ r$sample ~ outln
#(1, 2, 3) ~ r$choice ~ outln
(#(1) ~ filter { x | x > 1 }) ~ r$choice ~ outln
(1, 6) ~ r$int ~ outln
(0.5 ~ r$chance) ~ outln
((1 ~ r$branch)$value, (2 ~ r$branch)$value) ~ seq ~ outln
let n@Int: ((#(1, 2) ~ r$shuffle)#0) + 1
n > 0 ~ outln

// 並べ替えても中身は同じ。元の列は変わらない
let ys: 0..<50 ~ collect
(ys ~ r$shuffle)$sort = ys ~ outln
(ys ~ r$shuffle) = (ys ~ r$next$shuffle) ~ outln
((20, ys) ~ r$sample)$distinct$size ~ outln
// next した並びと、もとの並びは重ならない
let first: 100 ~ r$values
let second: 100 ~ r$next$values
(first$any { x | x ~ second$contains }) ~ outln
// 両端を含み、範囲を越えない
let dice: (6000, 1, 6) ~ r$ints
(dice$min ? 0, dice$max ? 0) ~ seq ~ outln
(-2147483647 - 1, 2147483647) ~ r$int ~ { x@Int | x = x } ~ outln
