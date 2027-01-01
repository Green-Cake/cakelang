// エラーの行: 3, 11, 17, 20, 28, 33, 36, 41
// 1つの間違いから、関係のないエラーが続かない
let a: undefined1
a + 1 ~ outln
a$foo$bar ~ outln
let b@Int: a
b + 1 ~ outln
let (c, d): a
c + d ~ outln

let A: [x@Int] <- Undefined2[x] {
    impl let hi: { self | super$hi + 1 }
}
(1 ~ A)$hi ~ outln
(1 ~ A)$other + 1 ~ outln

let B: [x@Int] { @Undefined3 { impl let add: { o, self | self } } }
(1 ~ B) + (2 ~ B) ~ outln
let E: enum { P; Q }
let f@E -> Int: match {
    R => 1
    P => 2
}
(E.P ~ f) + 1 ~ outln

let T: trait { let go@Self -> Int }
let C: [x@Int] {
    @T { impl let go: { self | undefined4 } }
}
let use1@T -> Int: { t | t$go }
(1 ~ C) ~ use1 ~ outln

let g<Undefined5>: { x | x }
1 ~ g ~ outln

let F: [x@Undefined6]
(1 ~ F)$x + 1 ~ outln
(1 ~ F) ~ match { F[y] => y + 1 } ~ outln

let xs: #(1, 2)
xs$map { x | x + undefined7 } ~ for { y | y + 1 ~ outln }
