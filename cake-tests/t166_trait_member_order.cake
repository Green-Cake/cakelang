// trait のブロックより前に書いたメンバーでも、self を trait の値として使える。
// trait のメンバーの最後が、関数の値の呼び出しでも、結果がそのまま返る
let Step: trait { let go@Int -> Self -> Step }
let End: [n@Int] {
    @Step { impl let go@Int -> Self -> Step: { i, self | self } }
}
let Wrap: [inner@Step]
let call: { f, n@Int | n ~ f }
let Count: [n@Int] {
    let judge@Self -> Step: { self | $n > 100 ~ if { $n ~ End } { self } }
    let wrapped@Self -> Wrap: { self | self ~ Wrap }
    @Step {
        impl let go@Int -> Self -> Step: { i, self |
            i < 0 ~ if { ({ x@Int | x ~ End }, i) ~ call } { (self ~ [n: $n + i])$judge }
        }
    }
}
let s@Step: 1 ~ Count
let a: 5 ~ s$go
a ~ outln
(200 ~ a$go) ~ outln
let b: -3 ~ s$go
b ~ outln
(1 ~ b$go) ~ outln
(1 ~ Count)$wrapped ~ outln

let Shape: enum {
    Dot
    let boxed@Self -> Wrap: { self | self ~ Wrap }
    @Step { impl let go@Int -> Self -> Step: { i, self | self } }
}
Shape.Dot$boxed ~ outln
