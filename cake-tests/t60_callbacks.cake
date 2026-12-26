// 関数を返す書き方と、番号つき
let xs: (1, 2) ~ seq
let fs: { x | { y | x * 10 + y } } ~ xs$map
({ f | 5 ~ f } ~ fs$map) ~ outln
({ i, x | i + x } ~ xs$mapIndexed) ~ outln
let add: { a, b | a + b }
({ f | 1 ~ f } ~ (add ~ xs$map)$map) ~ outln
((0, { a, x | a + x * 1.5 }) ~ xs$fold) ~ outln
