let add: { x, y | x + y }
(1, 2) ~ add ~ outln
let add3@Int -> Int -> Int: { x, y | x + y }
(3, 4) ~ add3 ~ outln
let inc: 1 ~ add
5 ~ inc ~ outln
let fact@Int -> Int: { n |
    (n <= 1) ~ if { 1 } { n * ((n - 1) ~ fact) }
}
10 ~ fact ~ outln
let fib: { n |
    (n < 2) ~ if { n } { ((n - 1) ~ fib) + ((n - 2) ~ fib) }
}
15 ~ fib ~ outln
let twice: { f, x | (x ~ f) ~ f }
({ y | y * 3 }, 2) ~ twice ~ outln
