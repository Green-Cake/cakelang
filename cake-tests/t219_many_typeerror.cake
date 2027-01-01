// エラーの行: 3, 4, 7, 9, 9, 12, 15, 16, 21, 22, 26, 30, 34, 35, 36, 41
// 型検査は、エラーがあっても最後まで続ける
let n@Int: "x"
let Person: [name@String, age@Itn]
let p: ("Ann", 3) ~ Person
p$name ~ outln
p$nme ~ outln
let twice@Int -> Int: { x | x * 2 }
("a" ~ twice) + true ~ outln
// 引数は、1つ間違えても残りを調べる
let add@Int -> Int -> Int: { a, b | a + b }
(1, "b") ~ add ~ outln

let Shape: enum { Circle[r@Double]; Sq[w@Double] }
let area@Shape -> Double: match {
    Circle[r] => r + oops
    Square[w] => w
}
let side@Shape -> Double: { s |
    let k: 1.0
    k + lost
    s ~ match { Circle[r] => r }
}

let T: trait { let go@Self -> Int; let stop@Self -> Int }
let Im: [x@Int] { @T { impl let go: { self | 1 }; impl let stop: { self | "s" } } }

// 型の本体の中
let Box: [v@Int] {
    let bad@Self -> Int: { self | $nothing }
    let good@Self -> Int: { self | $v }
}
(1 ~ Box)$good ~ outln
(1 ~ Box)$gone ~ outln
let g@Foo -> Int: { z | z + 1 }
true ~ if { undefinedName } { "s" } ~ outln

// 宣言し直した名前
let k: 1
let m: k + 1
let k: 2
