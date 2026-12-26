let sum@Int -> Int: { n |
    var acc@Int: 0
    (1, n) ~ irange ~ for { i | acc: acc + i }
    acc
}
1000 ~ sum ~ outln
let avg@Double -> Double -> Double: { a, b | (a + b) / 2.0 }
(1.0, 2.0) ~ avg ~ outln
let V: [x@Double, y@Double]
let v: (1.5, 2.5) ~ V
(v$x + v$y) ~ outln
