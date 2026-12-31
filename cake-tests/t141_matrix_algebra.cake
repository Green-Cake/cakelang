// 行列の分解と線形代数。分解したものを掛け戻し、元の行列に戻ることも確かめる
use `matrix`

let same: { a@Matrix, b@Matrix | (0.0000000001, b) ~ a$near }
let orthonormal: { q@Matrix | (q$transpose * q, q$cols ~ Matrix.identity) ~ same }
let close: { a@Double, b@Double | ((a - b) ~ Linear.M.abs) <= 0.000000001 * ((b ~ Linear.M.abs, 0.001) ~ Linear.M.max) }

// 行列式、逆行列、連立方程式
let a: [| 2, 1, 1; 4, -6, 0; -2, 7, 2 |]
(a$det, -16.0) ~ close ~ outln
((a$inverse ? a) * a, 3 ~ Matrix.identity) ~ same ~ outln
(([| 5; -2; 9 |] ~ a$solve) ? a, [| 1; 1; 2 |]) ~ same ~ outln
let singular: [| 1, 2, 3; 4, 5, 6; 7, 8, 9 |]
(singular$inverse = Maybe.Null, ([| 1; 2; 3 |] ~ singular$solve) = Maybe.Null, singular$rank) ~ seq ~ outln
(3 ~ [| 2, 0; 1, 1 |]$power, -1 ~ [| 2, 0; 0, 4 |]$power, 0 ~ a$power) ~ seq ~ outln

// ヒルベルト行列: 行列式は 1/6048000、固有値は公表されている値
let hilbert@Int -> Matrix: { n | (n, n, { i@Int, j@Int | 1.0 / (i + j + 1) }) ~ Matrix.generate }
((4 ~ hilbert)$det, 1.0 / 6048000.0) ~ close ~ outln
let e: (3 ~ hilbert)$eigen
(0..<3)$all { k | (e$values#k, #(1.4083189271236543, 0.1223270658539058, 0.0026873403557735)#k) ~ close } ~ outln
(e$vectors * (e$values ~ Matrix.diagonal) * e$vectors$transpose, 3 ~ hilbert) ~ same ~ outln

// LU、QR、コレスキー
let lu: a$lu
(lu$permutation * a, lu$lower * lu$upper) ~ same ~ outln
let tall: [| 1, 2; 3, 4; 5, 6; 7, 9 |]
let qr: tall$qr
(qr$q * qr$r, tall) ~ same ~ outln
qr$q ~ orthonormal ~ outln
let spd: [| 4, 2, 2; 2, 5, 3; 2, 3, 6 |]
spd$cholesky ~ match { Value[l] => (l * l$transpose, spd) ~ same; Null => false } ~ outln
([| 1, 2; 2, 1 |]$cholesky = Maybe.Null) ~ outln

// 特異値分解: 横長、階数の落ちた行列、0 の行列
#(tall, tall$transpose, singular, [| 1, 2; 2, 4; 3, 6 |], (3, 2) ~ Matrix.zeros) ~ for { m@Matrix |
    let s: m$svd
    ((s$u * (s$values ~ Matrix.diagonal) * s$v$transpose, m) ~ same, s$u ~ orthonormal, s$v ~ orthonormal, m$rank) ~ seq ~ outln
}
let svd: [| 3, 0; 4, 5 |]$svd            // 特異値は √45 と √5
((svd$values#0, 45.0 ~ Linear.M.sqrt) ~ close, (svd$values#1, 5.0 ~ Linear.M.sqrt) ~ close, ([| 3, 0; 4, 5 |]$condition, 3.0) ~ close) ~ seq ~ outln

// 一般逆行列と最小二乗法
let p: singular$pseudoInverse
((singular * p * singular, singular) ~ same, (p * singular * p, p) ~ same) ~ seq ~ outln
let xs: #(1, 2, 3, 4, 5)
let design: (#(1, 1, 1, 1, 1), xs) ~ seq ~ Matrix.ofColumns
let fit: (#(2.1, 3.9, 6.2, 7.8, 10.1) ~ Matrix.column) ~ design$leastSquares
(fit ? design, [| 0.05; 1.99 |]) ~ same ~ outln
([| 1; 2; 3 |] ~ [| 1, 2; 2, 4; 3, 6 |]$leastSquares) = Maybe.Null ~ outln

// 乱数で作った行列
let rnd: (42 ~ toLong) ~ java.util.Random<Long>
let random: { r@Int, c@Int | (r, c, { i, j | rnd$nextGaussian }) ~ Matrix.generate }
let r: (8, 8) ~ random
((r$inverse ? r) * r, 8 ~ Matrix.identity) ~ same ~ outln
let sym: r + r$transpose
let se: sym$eigen
(se$vectors * (se$values ~ Matrix.diagonal) * se$vectors$transpose, sym) ~ same ~ outln
let sv: r$svd
((sv$u * (sv$values ~ Matrix.diagonal) * sv$v$transpose, r) ~ same, (sv$values$reduce { x, y | x * y } ? 0.0, r$det ~ Linear.M.abs) ~ close) ~ seq ~ outln

// 共分散
([| 1, 2; 2, 4; 3, 7 |]$covariance, [| 1, 2.5; 2.5, 6.333333333333333 |]) ~ same ~ outln
