// 正方形に点をでたらめに打ち、円に入った割合から円周率を求めます。
use `math`
use `random`

let estimate@Int -> Random -> Double: { n, r |
    let xs: n ~ r$values
    let ys: n ~ r$next$values
    let inside: (0..<n)$count { i | ((xs#i, ys#i) ~ Math.hypot) <= 1.0 }
    4.0 * inside / n
}

// 同じ種（7）なら、いつも同じ結果です。unit ~ Random.fresh にすると毎回変わります。
let r: 7 ~ Random.of
#(100, 1000, 10000) ~ for { n | (n ~ str) + " 個: " + ((n, r) ~ estimate) ~ outln }
"本当の値: " + Math.pi ~ outln

// ほかにも
(5, 1, 6) ~ r$ints ~ outln
#("ショート", "チーズ", "モンブラン") ~ r$shuffle ~ outln
