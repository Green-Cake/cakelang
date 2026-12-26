// 見つからないかもしれない関数は T? を返す
let xs@Seq<Int>: (3, 1, 2) ~ seq
let none@Seq<Int>: seq
(xs$first, xs$last, xs$min, xs$max, xs$mean) ~ seq ~ outln
(none$first, none$last, none$min, none$max, none$mean) ~ seq ~ outln
((1 ~ xs$get), (9 ~ xs$get)) ~ seq ~ outln
({ x | x > 1 } ~ xs$find) ~ outln
({ x | x > 9 } ~ xs$find) ~ outln
({ a, b | a + b } ~ xs$reduce) ~ outln
({ a, b | a + b } ~ none$reduce) ~ outln
((xs$max ? 0) + 1) ~ outln
xs$first ~ match { Value[n] => "先頭 " + n; Null => "空" } ~ outln
(("12" ~ tryInt), ("x" ~ tryInt), ("1.5" ~ tryDouble), (true ~ tryDouble)) ~ seq ~ outln
let f: { n@Int? | (n ? -1) }
(xs$first ~ f, none$first ~ f, "7" ~ tryInt ~ f) ~ seq ~ outln
// else のない if
let g: { x | x > 0 ~ if { x } }
((5 ~ g), (0 - 5) ~ g) ~ seq ~ outln
let h: { x | x > 0 ~ if { x > 10 ~ if { "大" } } }
((5 ~ h), (15 ~ h), (0 ~ h)) ~ seq ~ outln
let k@Int -> Int: { x | x > 0 ~ if { x * 2 } ? 0 }
((5 ~ k), (0 ~ k)) ~ seq ~ outln
let v: true ~ if { 1 }
v ~ outln
let w: false ~ if { "a" }
(w ? "b") ~ outln
let u: { x | x > 0 ~ if { "x" ~ outln } }
3 ~ u
let say@Int -> Unit: { x | x > 0 ~ if { x ~ outln } }
3 ~ say
let down: { n | n > 0 ~ if { (n - 1) ~ down } }
(100000 ~ down) ~ outln
let end: { n | n > 0 ~ if { (n - 1) ~ end } { "終わり" } }
let start: { n | n > 0 ~ if { n ~ end } }
(100000 ~ start) ~ outln
var i: 0
loop { i: i + 1; i < 5 ~ if { true } }
i ~ outln
({ i | i < 4 ~ if { i * i } } ~ produce) ~ outln
({ x | x + 1 } & tryInt) ~ { c | (1 ~ c) ~ outln }
