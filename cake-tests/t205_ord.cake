// @Ord: 自分の型の大小、sort、min、max、Java の Comparable
let Ver: [major@Int, minor@Int] {
    @Ord { impl let compare: { o, self | $major = o$major ~ if { $minor - o$minor } { $major - o$major } } }
    @Show { impl let show: { self | $major + "." + $minor } }
}
let a: (1, 2) ~ Ver
let b: (1, 10) ~ Ver
(a < b, a >= b, a <= a, a > b) ~ seq ~ outln
let vs: #((2, 0) ~ Ver, b, a)
vs$sort ~ outln
vs$sortDesc ~ outln
(vs$min$get, vs$max$get) ~ seq ~ outln
let Item: [v@Ver, n@String]
(#((b, "x") ~ Item, (a, "y") ~ Item)$sortBy { i | i$v })$map { i | i$n } ~ outln
// Java の Comparable
let m: unit ~ java.util.TreeMap
(b, "b") ~ m$put
(a, "a") ~ m$put
m ~ outln
(a, java.lang.Comparable) ~ is ~ outln
// 継承
let Pre: [major@Int, minor@Int, tag@String] <- Ver[major, minor]
((1, 5, "rc") ~ Pre) < b ~ outln
b > ((1, 5, "rc") ~ Pre) ~ outln
// enum
let Size: enum {
    S; M; L[n@Int]
    let rank: { self | self ~ match { S => 0; M => 1; L[n] => 1 + n } }
    @Ord { impl let compare: { o, self | self$rank - o$rank } }
}
let l: 3 ~ Size.L
(Size.S < Size.M, l < Size.M) ~ seq ~ outln
#(l, Size.M, Size.S)$sort ~ outln
let f: { x, y | x < y }
((a, b) ~ f) ~ outln
