let T: trait {
    let f@Self -> Int
}
let A: [x@Int] {
    let f: { self | 1 }
}
let useT@T -> Int: { t | t$f }
(1 ~ A) ~ useT ~ outln
