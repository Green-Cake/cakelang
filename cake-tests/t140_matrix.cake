// 行列の記法、match、基本の計算
use `matrix`

let a: [| 1, 2; 3, 4 |]
let b: [|
    0, 1;
    1, 0
|]
a ~ outln
(a + b, a - b, a * b, 2 * a, a / 2, -a) ~ seq ~ for { m@Matrix | m ~ outln }
(a = [| 1.0, 2; 3, 2 * 2 |], a != b, a = a$transpose$transpose) ~ seq ~ outln

// ---------- match ----------

let what@Matrix -> String: match {
    [| x |] => "1x1: " + x
    [| 1, 0; 0, 1 |] => "2 次の単位行列"
    [| 0, _; _, -1.5 |] => "0 と -1.5"
    [| p, q; q, r |] => "対称: " + q                 // 同じ名前は、等しいときだけ合う
    [| p, q; r, s |] => "2x2: " + (p * s - q * r)
    [| n x n |] => "正方 " + n
    [| 1 x c |] => "1 行 " + c + " 列"
    [| 3x2 |] => "ちょうど 3x2"
    [| r x _ |] => r + " 行"
}
#([| 5 |], 2 ~ Matrix.identity, [| 0, 7; 8, -1.5 |], [| 1, 2; 2, 5 |], a, 3 ~ Matrix.identity,
    [| 1, 2, 3 |], [| 1, 2; 3, 4; 5, 6 |], (4, 2) ~ Matrix.ones) ~ for { m | m ~ what ~ outln }

// 受け取った行数は Int、要素は Double
let area@Matrix -> Int: { m | m ~ match { [| r x c |] => r * c } }
((2, 3) ~ Matrix.zeros ~ area) ~ outln
let [| p, q; r, s |]: a
p + q + r + s ~ outln
let [| h x w |]: (2, 5) ~ Matrix.ones
(h, w) ~ seq ~ outln

// ほかのパターンの中と、型の分からない値
a$inverse ~ match { Value[[| i, _; _, _ |]] => ((i + 2.0) ~ Linear.M.abs) < 0.000000001 ~ outln; _ => "なし" ~ outln }
let any@_ -> String: match { [| n x n |] => "正方行列"; 1 => "いち"; _ => "ほか" }
(a ~ any, 1 ~ any, "a" ~ any, [| 1, 2 |] ~ any) ~ seq ~ outln
// 受け取った名前を閉じ込める
let scaler: a ~ match { [| k, _; _, _ |] => { x | x * (k + 9) }; _ => { x | x } }
(4 ~ scaler) ~ outln

// ---------- 作る、取り出す ----------

(#(#(1, 2), #(3, 4)) ~ Matrix.ofRows, #(#(1, 2), #(3, 4)) ~ Matrix.ofColumns, #(1, 2) ~ Matrix.row, #(1, 2) ~ Matrix.column) ~ seq ~ for { m@Matrix | m ~ outln }
#(1, 2.5) ~ Matrix.diagonal ~ outln
let m: (3, 4, { i, j | i * 10 + j }) ~ Matrix.generate
m ~ outln
((1, 2) ~ m$at, 1 ~ m$rowAt, 3 ~ m$colAt, m$shape) ~ seq ~ outln
((1, 1, 2, 2) ~ m$block, (0, 0) ~ m$without, (0, 0, 99.0) ~ m$with) ~ seq ~ for { x@Matrix | x ~ outln }
(b ~ a$beside, b ~ a$above, b ~ a$hadamard, b ~ a$kronecker) ~ seq ~ for { x@Matrix | x ~ outln }
({ x | x * x } ~ a$map) ~ outln
(m$sum, m$rowSums, m$colMeans, a$trace, a$norm, b ~ a$dot) ~ seq ~ outln
[| 0.1, 1234567.5; -0.00001, 1 / 3.0 |] ~ outln
(40, 2) ~ Matrix.zeros ~ outln
a * [| 1, 2, 3 |] ~ outln                     // 大きさが合わない
