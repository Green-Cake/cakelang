let T: trait {
    let x@Int
    let area@Self -> Double
    let twice: { self | self$x * 2 }
}
let U: [impl<T> x@Int, impl<T> area@Double, tag@String] { let hi: { self | $tag + $x } }
let V: [w@Double] {
    @T { impl let x: 7
         impl let area: { self | $w * $w } }
}
let W: [impl<T> x@Int, w@Double] { @T { impl let area: { self | $w + $x } } }
let show@T -> Unit: { t | (t$x, " ", t$area, " ", t$twice) ~ out; unit ~ outln }
let u: (3, 1.5, "u") ~ U
u ~ show
(2.0 ~ V) ~ show
((4, 0.5) ~ W) ~ show
u$hi ~ outln
u$x ~ outln
((2.0 ~ V)$x) ~ outln
((u, T) ~ is) ~ outln
