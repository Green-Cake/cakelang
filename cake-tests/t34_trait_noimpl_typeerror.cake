let T: trait {
    let f@Self -> Int
}
let A: [x@Int] {
    @T {
        let f: { self | 1 }
    }
}
(1 ~ A) ~ outln
