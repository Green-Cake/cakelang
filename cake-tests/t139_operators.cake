// + - * / = と表示を、trait で自分の型に付ける（operators.cake は自動で読み込まれる）
let Vec: [x@Double, y@Double] {
    @Add { impl let add: { o, self | ($x + o$x, $y + o$y) ~ Vec } }
    @Sub { impl let sub: { o, self | ($x - o$x, $y - o$y) ~ Vec } }
    @Scale { impl let scale: { k, self | ($x * k, $y * k) ~ Vec } }
    @Neg { impl let neg: { self | (-$x, -$y) ~ Vec } }
    @Show { impl let show: { self | "<" + $x + ", " + $y + ">" } }
}
let v: (1.0, 2.0) ~ Vec
let w: (3.0, 5.0) ~ Vec
v + w - v ~ outln
v * 2 + 2 * w / 4 + -v ~ outln          // unscale は既定の実装を使う
(v + w)$x ~ outln                       // 結果も Vec
"v = " + v ~ outln
(v = ((1.0, 2.0) ~ Vec), v != w) ~ seq ~ outln

// 型が分からないときは、実行時に選ぶ
let twice@_ -> _: { a | a + a }
(v ~ twice, 3 ~ twice, "ab" ~ twice) ~ seq ~ outln
#(v, w, v)$reduce { a, b | a + b } ~ outln

// 分数: 掛け算、割り算、等しさ
let Ratio: [n@Int, d@Int] {
    @Add { impl let add: { o, self | ($n * o$d + o$n * $d, $d * o$d) ~ Ratio } }
    @Mul { impl let mul: { o, self | ($n * o$n, $d * o$d) ~ Ratio } }
    @Div { impl let div: { o, self | ($n * o$d, $d * o$n) ~ Ratio } }
    @Eq { impl let eq: { o, self | $n * o$d = o$n * $d } }
    @Hash { impl let hash: { self | ($n * 1.0 / $d)$hashCode } }
    @Show { impl let show: { self | $n + "/" + $d } }
}
let half: (1, 2) ~ Ratio
let third: (1, 3) ~ Ratio
(half + third, half * third, half / third) ~ seq ~ outln
(half = ((2, 4) ~ Ratio), half = third, half != ((3, 6) ~ Ratio)) ~ seq ~ outln

// 継承した型でも使える
let Named: [name@String, a@Double, b@Double] <- Vec[a, b]
(("p", 10.0, 20.0) ~ Named) + v ~ outln

// 同じ名前を enum のバリアントに使っても、ぶつからない
let Expr: enum { Num[v@Int]; Add[l@Expr, r@Expr] }
let eval@Expr -> Int: match { Num[k] => k; Add[l, r] => (l ~ eval) + (r ~ eval) }
((2 ~ Expr.Num, 3 ~ Expr.Num) ~ Expr.Add ~ eval) ~ outln
