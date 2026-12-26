let find: { xs, target |
    xs ~ for { x | (x = target) ~ if { return "found" } }
    "none"
}
(#(1, 2, 3) ~ collect, 2) ~ find ~ outln
(#(1, 2, 3) ~ collect, 9) ~ find ~ outln
let early: { n |
    (n > 5) ~ if { return n * 10 }
    n
}
7 ~ early ~ outln
3 ~ early ~ outln
