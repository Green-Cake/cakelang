var s: 0
(1, 100) ~ irange ~ for { i | s: s + i }
s ~ outln
let xs: #(1, 2, 3, 4) ~ collect
xs ~ outln
(xs ~ map { x | x * x }) ~ outln
(xs ~ filter { x | x % 2 = 0 }) ~ outln
var n: 0
loop { n: n + 1; n < 5 }
n ~ outln
"abc" ~ for { ch | ch ~ out }
unit ~ outln
