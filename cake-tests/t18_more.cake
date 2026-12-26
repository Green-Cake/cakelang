let pairSum: { (a, b) | a + b }
let P: [x@Int, y@Int]
((3, 4) ~ P) ~ pairSum ~ outln
let firstBig: { xs, lim |
    xs ~ for { x | (x > lim) ~ if { return x } }
    -1
}
((#(1, 5, 9) ~ collect), 4) ~ firstBig ~ outln
let adders: #(1, 2, 3) ~ collect ~ map { k | { x | x + k } }
(adders ~ map { f | 10 ~ f }) ~ outln
let Acc: [total@Int] {
    let add: { n, self | ($total + n) ~ Self }
    let get: { self | $total }
}
let a0: 0 ~ Acc
let a3: (#(1, 2, 3) ~ collect) ~ map { n | n } ~ collect
(6 ~ (5 ~ a0$add)$add)$get ~ outln
let inner: { n |
    let sub: { a, b | a - b }
    let f: (_, n) ~ sub
    100 ~ f
}
7 ~ inner ~ outln
let g: { x |
    let for: { y | "shadowed" }
    (1, 2) ~ irange ~ for! { i | i ~ out }
    unit ~ outln
    x ~ for
}
5 ~ g ~ outln
let typeName<Int>: { x | "I" }
let typeName<Double>: { x | "D" }
let tn: { v | v ~ typeName }
(1 ~ tn) + (1.5 ~ tn) ~ outln
#(1, 2) ~ collect ~ for { $toString ~ out }
unit ~ outln
