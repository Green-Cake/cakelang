let parts: "a,b,c"$splitByComma
parts ~ outln
let n: parts ~ size
n = 3 ~ if { "three" ~ outln } ? "other" ~ outln
let r: run { 1 + 2 }
r ~ outln
let v: (5, Int) ~ is ~ if { "int" } ? "not"
v ~ outln
let lines: #("x", "y", "z") ~ collect
let (first, _rest): lines
first ~ outln
rest ~ outln
let idx: lines ~ withIndex ~ collect
(idx#1)$v ~ outln
var flag: false
flag: flag ~ not
flag ~ outln
let safeDiv: { a, b | (b = 0) ~ if { Maybe.Null } ? a / b }
((10, 2) ~ safeDiv ? "ng") ~ outln
((10, 0) ~ safeDiv ? "ng") ~ outln
