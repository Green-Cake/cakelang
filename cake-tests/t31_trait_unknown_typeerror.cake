let T: trait {
    let f@Self -> Int
}
let A: [x@Int] {
    @T {
        impl let g: { self | 1 }
    }
}
