let Point: [x@Int, y@Int] {
    let len2: { self | self$x * self$x + self$y * self$y }
    let shift: { d, self | (self$x + d, self$y + d) ~ Self }
}
let p: (3, 4) ~ Point
p$x ~ outln
p$len2 ~ outln
(1 ~ p$shift)$x ~ outln
(p ~ Point.x) ~ outln
let (a, b): p
(a + b) ~ outln
p ~ outln
