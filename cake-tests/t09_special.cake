let sub: { a, b | a - b }
let minus1: (_, 1) ~ sub
10 ~ minus1 ~ outln
let f: { xs |
    let map: { x | "shadow" }
    (xs ~ map! { x | x + 1 }) ~ collect
}
(#(1, 2) ~ collect) ~ f ~ outln
let show<Int>: { x | "int:" + x }
let show<String>: { x | "str:" + x }
1 ~ show ~ outln
"a" ~ show ~ outln
