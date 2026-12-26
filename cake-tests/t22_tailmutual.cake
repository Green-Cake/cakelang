let isEven: { n | (n = 0) ~ if { true } { (n - 1) ~ isOdd } }
let isOdd: { n | (n = 0) ~ if { false } { (n - 1) ~ isEven } }
(100001 ~ isEven) ~ outln
let count@Int -> Int -> Int: { n, acc | (n = 0) ~ if { acc } { (n - 1, acc + 2) ~ count } }
(1000000, 0) ~ count ~ outln
