let sign: { n |
    (n > 0) ~ if { "pos" } ? (n < 0) ~ if { "neg" } ? "zero"
}
5 ~ sign ~ outln
-3 ~ sign ~ outln
0 ~ sign ~ outln
let r: false ~ if { 1 }
r ~ outln
("12" ~ tryInt) ? 0 ~ outln
("x" ~ tryInt) ? 0 ~ outln
let m@Int: (3 > 2) ~ if { 10 } ? 20
m ~ outln
