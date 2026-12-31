// 型注釈に同じブロックの型が出てくる関数も、宣言より前の本体から呼べる
let B: [n@Int]
let f@Int -> B: { x | x ~ later }
let T: [n@Int] {
    let make@Self -> B: { self | $n ~ later }
    let twice: { self | (self$make)$n * 2 }
}
let later@Int -> B: { x | (x + 1) ~ B }
1 ~ f ~ outln
(5 ~ T)$make ~ outln
(5 ~ T)$twice ~ outln

// 使う型が、呼ぶ関数よりも後にある
let g: { x@Int | x ~ wrap }
let W: [b@B, tag@String]
let wrap@Int -> W: { x | (x ~ B, "w") ~ W }
3 ~ g ~ outln

namespace N {
    let P: [x@Int]
    let Q: [p@P] { let next@Self -> Q: { self | $p ~ step } }
    let step@P -> Q: { p | ((p$x + 1) ~ P) ~ Q }
}
(((1 ~ N.P) ~ N.Q)$next$next)$p$x ~ outln

// 相互再帰と、関数の本体の中
let outer: { n@Int |
    let R: [v@Int]
    let even@R -> Bool: { r | r$v = 0 ~ if { true } { ((r$v - 1) ~ R) ~ odd } }
    let odd@R -> Bool: { r | r$v = 0 ~ if { false } { ((r$v - 1) ~ R) ~ even } }
    n ~ R ~ even
}
(10 ~ outer, 7 ~ outer) ~ seq ~ outln
