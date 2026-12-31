// 同梱のライブラリも使えます。
use `matrix`

let a: [| 1.0, 2.0; 3.0, 4.0 |]
let b: [| 0.0, 1.0; 1.0, 0.0 |]

a * b ~ outln
a + a ~ outln
a$det ~ outln
a$inverse ~ outln
