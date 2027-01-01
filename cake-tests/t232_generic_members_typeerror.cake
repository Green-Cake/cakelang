// エラーの行: 4, 5, 6, 7, 8, 9, 13, 17, 18
// Dict や、型引数のある型のメンバーは、値の型引数に合わなければ型エラー
let d: #("a": 1)
(1, 2) ~ d$put
("b", "x") ~ d$put
(("b", 2) ~ d$put)#"b" + true ~ outln
let v@String: (d$filter { k, v | true })#"a"
let k@Int: (d ~ d$merge)$keys#0
"a" ~ (#(1, 2) ~ Set.of)$put

let Cell: [v@T!] {
    let with@T! -> Self -> Self: { x, self | x ~ Self }
    let bad@String -> Self -> Self: { x, self | x ~ $v$oops }
    let get@Self -> T!: { self | $v }
}
let c: 5 ~ Cell
"x" ~ c$with
let s@String: (6 ~ c$with)$get
