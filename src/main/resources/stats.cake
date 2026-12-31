// 統計: 基本の統計量、t 分布と F 分布、単回帰と重回帰
//
//   ("visitors", "sales") ~ df$regress                      単回帰（sales を visitors で説明する）
//   (("visitors", "month") ~ seq, "sales") ~ df$regress     重回帰
//   (xs, ys) ~ Stats.regress                                Seq から。重回帰なら xs は列の Seq
//
//   let m: ("visitors", "sales") ~ df$regress
//   m$show                          係数、標準誤差、t 値、p 値、決定係数などの表を書く
//   (300 ~ m$predict) ~ outln       予測。重回帰なら (300, 4) ~ seq ~ m$predict
//   m$chart、m$residualChart        散布図と回帰直線、残差のグラフ
//
// 数でないセルのある行は除く（除いた数は m$dropped）。

use `chart`

namespace Stats {

    let M: java.lang.Math

    // ---------- 基本の統計量 ----------

    // 数の Seq を Double の Seq に
    let numbers: { xs | (xs ~ collect)$map { v | (v ~ Plot.num) ? ({ "数ではありません: " + v } ~ panic) } ~ collect }

    let dot@Seq<Double> -> Seq<Double> -> Double: { a, b |
        var s: 0.0
        a$size ~ repeat { i | s: s + (a#i) * (b#i) }
        s
    }
    let total@Seq<Double> -> Double: { a |
        var s: 0.0
        a ~ for { x | s: s + x }
        s
    }
    let average@Seq<Double> -> Double: { a | (a ~ total) / a$size }
    // 平均を引いたもの
    let centered@Seq<Double> -> Seq<Double>: { a |
        let m: a ~ average
        a$map { x | x - m } ~ collect
    }

    let mean: { xs | xs ~ numbers ~ average }
    // 不偏分散（n - 1 で割る）と標準偏差
    let variance: { xs | (xs, xs) ~ covariance }
    let sd: { xs | xs ~ variance ~ M.sqrt }
    let covariance: { xs, ys |
        let a: xs ~ numbers ~ centered
        let b: ys ~ numbers ~ centered
        (a$size != b$size) ~ if { panic { "2 つの列の長さが違います: " + a$size + " と " + b$size } }
        ((a, b) ~ dot) / (a$size - 1)
    }
    // 相関係数
    let correlation: { xs, ys | ((xs, ys) ~ covariance) / ((xs ~ sd) * (ys ~ sd)) }

    // ---------- 分布 ----------

    // ln Γ(x)（Lanczos の近似。x > 0）
    let lanczos@Seq<Double>: #(676.5203681218851, -1259.1392167224028, 771.32342877765313, -176.61502916214059, 12.507343278686905, -0.13857109526572012, 0.0000099843695780195716, 0.00000015056327351493116) ~ collect
    let logGamma@Double -> Double: { x |
        x < 0.5 ~ if { ((M.PI / ((M.PI * x) ~ M.sin)) ~ M.log) - ((1.0 - x) ~ logGamma) } {
            let z: x - 1.0
            var a: 0.99999999999980993
            lanczos$size ~ repeat { i | a: a + (lanczos#i) / (z + i + 1.0) }
            let t: z + 7.5
            0.5 * ((2.0 * M.PI) ~ M.log) + (z + 0.5) * (t ~ M.log) - t + (a ~ M.log)
        }
    }

    // 正則化した不完全ベータ関数 I_x(a, b)
    let incompleteBeta@Double -> Double -> Double -> Double: { x, a, b |
        x$isNaN || (x <= 0.0) ~ if { x$isNaN ~ if { x } { 0.0 } } {
            x >= 1.0 ~ if { 1.0 } {
                x > (a + 1.0) / (a + b + 2.0) ~ if { 1.0 - ((1.0 - x, b, a) ~ betaTail) } { (x, a, b) ~ betaTail }
            }
        }
    }
    // 連分数による計算（Lentz の方法）。x が小さい側で速く収束する
    let betaTail@Double -> Double -> Double -> Double: { x, a, b |
        let tiny: (10.0, -300.0) ~ M.pow
        let safe: { v@Double | (v ~ M.abs) < tiny ~ if { tiny } { v } }
        let front: (((a + b) ~ logGamma) - (a ~ logGamma) - (b ~ logGamma) + a * (x ~ M.log) + b * ((-x) ~ M.log1p)) ~ M.exp
        var c: 1.0
        var d: 1.0 / ((1.0 - (a + b) * x / (a + 1.0)) ~ safe)
        var h: d
        var m: 1
        loop {
            let even: m * (b - m) * x / ((a + 2.0 * m - 1.0) * (a + 2.0 * m))
            d: 1.0 / ((1.0 + even * d) ~ safe)
            c: (1.0 + even / c) ~ safe
            h: h * d * c
            let odd: -(a + m) * (a + b + m) * x / ((a + 2.0 * m) * (a + 2.0 * m + 1.0))
            d: 1.0 / ((1.0 + odd * d) ~ safe)
            c: (1.0 + odd / c) ~ safe
            h: h * d * c
            m: m + 1
            ((d * c - 1.0) ~ M.abs) > 0.000000000000001 && (m < 10000)
        }
        front * h / a
    }

    // t 分布（自由度 df）で、絶対値が t 以上になる確率（両側の p 値）
    let tTest@Double -> Double -> Double: { t, df | (df / (df + t * t), df / 2.0, 0.5) ~ incompleteBeta }
    // F 分布（自由度 d1, d2）で、f 以上になる確率
    let fTest@Double -> Double -> Double -> Double: { f, d1, d2 | (d2 / (d2 + d1 * f), d2 / 2.0, d1 / 2.0) ~ incompleteBeta }
    // t 分布で、絶対値がこれ以下になる確率が level の値（0.95 なら 95% 信頼区間に使う）
    let tQuantile@Double -> Double -> Double: { level, df |
        (level > 0.0) && (level < 1.0) ~ if { unit } { panic { "信頼度は 0 と 1 の間の数です: " + level } }
        var lo: 0.0
        var hi: 1.0
        loop { let more: ((hi, df) ~ tTest) > 1.0 - level; more ~ if { hi: hi * 2.0 }; more }
        200 ~ repeat { i |
            let mid: (lo + hi) / 2.0
            ((mid, df) ~ tTest) > 1.0 - level ~ if { lo: mid } { hi: mid }
        }
        (lo + hi) / 2.0
    }

    // ---------- 回帰 ----------

    // xs は数の Seq（単回帰）か、列の Seq（重回帰）
    let regress: { xs, ys |
        let all: xs ~ collect
        let many: (all$isEmpty ~ not) && ((all#0, Seq) ~ is)
        let names: many ~ if { (1..all$size)$map { i | "x" + i } ~ collect } { ("x") ~ seq }
        (names, many ~ if { all } { all ~ seq }, "y", ys) ~ fit
    }

    // 名前の付いた列から、最小二乗法で係数を求める（切片を含む）
    let fit: { names, columns, response@String, ys |
        let cols: columns$map { c | Plot.num ~ c$map ~ collect } ~ collect
        let y0: Plot.num ~ (ys ~ collect)$map ~ collect
        let titles: names ~ collect
        let count: y0$size
        cols ~ forIndexed { e |
            (e$v$size != count) ~ if { panic { "列の長さが違います: " + (titles#(e$i)) + " は " + e$v$size + "、" + response + " は " + count } }
            (Plot.has ~ e$v$any) ~ if { unit } { panic { "数の列ではありません: " + (titles#(e$i)) } }
        }
        (Plot.has ~ y0$any) ~ if { unit } { panic { "数の列ではありません: " + response } }
        // すべての列に数がある行だけを使う
        let rows: (0..<count)$filter { r | ((y0#r) ~ Plot.has) && ({ c | (c#r) ~ Plot.has } ~ cols$all) } ~ collect
        let pick@_ -> Seq<Double>: { c | rows$map { r | (c#r) ? 0.0 } ~ collect }
        let xs: cols$map { c | c ~ pick } ~ collect
        (titles, xs, response, y0 ~ pick, count - rows$size) ~ solve
    }

    let solve@Seq<String> -> Seq<Seq<Double>> -> String -> Seq<Double> -> Int -> _: { names, xs, response, ys, dropped |
        let n: ys$size
        let p: xs$size
        (n < p + 2) ~ if { panic { "データが足りません: 説明変数が " + p + " 個なら、数のそろった行が " + (p + 2) + " 行以上必要です（今は " + n + " 行）" } }
        // 平均を引いてから QR 分解する（切片は最後に求める）。桁落ちを防ぐため、直交化は 2 回行う
        let yc: ys ~ centered
        let q: unit ~ Builder
        let r: unit ~ Builder                    // R の列
        p ~ repeat { j |
            let start: (xs#j) ~ centered
            var v@Seq<Double>: start
            let col: (0..j)$map { i | 0.0 } ~ Builder
            2 ~ repeat { pass |
                j ~ repeat { i |
                    let qi@Seq<Double>: q#i
                    let k: (qi, v) ~ dot
                    let w: v
                    v: (0..<n)$map { a | (w#a) - k * (qi#a) } ~ collect
                    (i, (col#i) + k) ~ col$set
                }
            }
            let size0: (start, start) ~ dot ~ M.sqrt
            let size: (v, v) ~ dot ~ M.sqrt
            let magnitude: ((xs#j, xs#j) ~ dot) ~ M.sqrt
            (size0 <= 0.0000000000001 * magnitude) ~ if { panic { (names#j) + " の値がすべて同じなので、係数を決められません" } }
            (size <= 0.0000001 * size0) ~ if { panic { (names#j) + " はほかの説明変数の組み合わせで表せるので、係数を決められません（多重共線性）" } }
            (j, size) ~ col$set
            col$build ~ r$add
            let last: v
            (last$map { a | a / size } ~ collect) ~ q$add
        }
        // R の逆行列（列ごと）
        let inverse@Seq<Seq<Double>>: (0..<p)$map { k |
            let z: (0..<p)$map { i | 0.0 } ~ Builder
            (k, 1.0 / ((r#k)#k)) ~ z$set
            k ~ repeat { step |
                let i: k - 1 - step
                var s: 0.0
                (k - i) ~ repeat { m | s: s + ((r#(i + 1 + m))#i) * (z#(i + 1 + m)) }
                (i, -s / ((r#i)#i)) ~ z$set
            }
            z$build
        } ~ collect
        let qty@Seq<Double>: (0..<p)$map { j | let qj@Seq<Double>: q#j; (qj, yc) ~ dot } ~ collect
        let slopes@Seq<Double>: (0..<p)$map { i |
            var s: 0.0
            p ~ repeat { k | s: s + ((inverse#k)#i) * (qty#k) }
            s
        } ~ collect
        // (X'X)^-1。切片の行と列は、平均から求める
        let means@Seq<Double>: xs$map { x | x ~ average } ~ collect
        let c@Seq<Seq<Double>>: (0..<p)$map { i | (0..<p)$map { j |
            var s: 0.0
            p ~ repeat { k | s: s + ((inverse#k)#i) * ((inverse#k)#j) }
            s
        } ~ collect } ~ collect
        let cm@Seq<Double>: c$map { row | (row, means) ~ dot } ~ collect
        let first@Seq<Double>: (1.0 / n + ((cm, means) ~ dot)) ~ (cm$map { v | -v })$prepend ~ collect
        let rest@Seq<Seq<Double>>: (0..<p)$map { i | (-(cm#i)) ~ (c#i)$prepend ~ collect } ~ collect
        let intercept: (ys ~ average) - ((slopes, means) ~ dot)
        let coefficients@Seq<Double>: intercept ~ slopes$prepend ~ collect
        (response, names, xs, ys, coefficients, first ~ rest$prepend ~ collect, dropped) ~ Regression
    }

    // ---------- 表示 ----------

    // 有効数字 5 桁。とても小さい数と大きい数は指数で書く
    let number@Double -> String: { v |
        v$isNaN ~ if { "NaN" } {
            v$isInfinite ~ if { v > 0.0 ~ if { "Inf" } { "-Inf" } } {
                let size: v ~ M.abs
                v = 0.0 ~ if { "0" } {
                    (size < 0.0001) || (size >= 10000000.0) ~ if {
                        v ~ (("0.###E0", Plot.symbols) ~ java.text.DecimalFormat)$format<Double>
                    } {
                        // 整数の部分が 5 桁を越えても、切り捨てない
                        let digits: (5, ((size ~ M.log10) ~ M.floor ~ toInt) + 1) ~ M.max
                        ((digits ~ java.math.MathContext<Int>) ~ (v ~ java.math.BigDecimal<Double>)$round)$stripTrailingZeros$toPlainString
                    }
                }
            }
        }
    }
    let pNumber@Double -> String: { p | p < 0.00000000000000022 ~ if { "< 2.2E-16" } { p ~ number } }
    let stars@Double -> String: { p | p < 0.001 ~ if { "***" } { p < 0.01 ~ if { "**" } { p < 0.05 ~ if { "*" } { "" } } } }

    // 等幅の文字で書いたときの幅（日本語などは 2 文字分）で、そろえる
    let textWidth@String -> Int: { s | (s$codePoints$toArray$map { c | c >= 11904 ~ if { 2 } { 1 } })$sum }
    let padLeft: { w@Int, s@String | (((0, w - (s ~ textWidth)) ~ M.max) ~ " "$repeat) + s }
    let padRight: { w@Int, s@String | s + (((0, w - (s ~ textWidth)) ~ M.max) ~ " "$repeat) }
    // 文字列の行の Seq を、列をそろえた文にする（1 列目は左寄せ、ほかは右寄せ）
    let align: { rows@Seq<Seq<String>> |
        let widths: (0..<(rows#0)$size)$map { c | (rows$map { r | (r#c) ~ textWidth })$max ? 0 } ~ collect
        "\n" ~ (rows$map { r | ("  " ~ (r$mapIndexed { c, s | (widths#c, s) ~ (c = 0 ~ if { padRight } { padLeft }) })$join)$stripTrailing })$join
    }
}

// 回帰の結果。係数などの並びは、切片が先頭で、そのあとに説明変数が続く
let Regression: [
    response@String, names@Seq<String>, xs@Seq<Seq<Double>>, ys@Seq<Double>,
    coefficients@Seq<Double>, inverse@Seq<Seq<Double>>, dropped@Int
] {
    let terms: { self | "(切片)" ~ $names$prepend ~ collect }
    let intercept: { self | $coefficients#0 }
    let slope: { self | $coefficients#1 }                    // 1 つ目の説明変数の係数
    // 名前から係数を引く
    let coef: { name, self |
        let i: name ~ $names$indexOf
        (i < 0) ~ if { panic { "説明変数がありません: " + name } }
        $coefficients#(i + 1)
    }

    // ---------- あてはまり ----------

    let n: { self | $ys$size }
    let df: { self | $ys$size - $coefficients$size }        // 残差の自由度
    let fitted: { self |
        let b: $coefficients
        let cols: $xs
        (0..<$ys$size)$map { r |
            var s: b#0
            cols$size ~ repeat { j | s: s + (b#(j + 1)) * ((cols#j)#r) }
            s
        } ~ collect
    }
    let residuals: { self |
        let f@Seq<Double>: self$fitted
        self$ys$mapIndexed { i, y | y - (f#i) } ~ collect
    }
    let rss: { self | let e@Seq<Double>: self$residuals; (e, e) ~ Stats.dot }         // 残差平方和
    let tss: { self | let y: self$ys ~ Stats.centered; (y, y) ~ Stats.dot }           // 全平方和
    let sigma: { self | (self$rss / self$df) ~ Stats.M.sqrt }                         // 残差の標準誤差
    let r2: { self | 1.0 - self$rss / self$tss }                                      // 決定係数
    let adjustedR2: { self | 1.0 - (self$rss / self$df) / (self$tss / (self$n - 1)) } // 自由度調整済み
    let f: { self | ((self$tss - self$rss) / self$names$size) / (self$rss / self$df) }
    let fP: { self | (self$f, self$names$size ~ toDouble, self$df ~ toDouble) ~ Stats.fTest }

    // ---------- 係数ごと ----------

    let standardErrors: { self |
        let s: self$sigma
        self$inverse$mapIndexed { i, row | s * ((row#i) ~ Stats.M.sqrt) } ~ collect
    }
    let tValues: { self |
        let se@Seq<Double>: self$standardErrors
        self$coefficients$mapIndexed { i, b | b / (se#i) } ~ collect
    }
    let pValues: { self |
        let d: self$df ~ toDouble
        self$tValues$map { t | (t, d) ~ Stats.tTest } ~ collect
    }
    // 係数の信頼区間 [下限, 上限] の Seq: 0.95 ~ m$confidence
    let confidence: { level, self |
        let q: (level, self$df ~ toDouble) ~ Stats.tQuantile
        let se@Seq<Double>: self$standardErrors
        self$coefficients$mapIndexed { i, b | (b - q * (se#i), b + q * (se#i)) ~ seq } ~ collect
    }

    // ---------- 予測 ----------

    // 1 つの点の説明変数（切片の 1 を付ける）
    let point: { x, self |
        let v: (x ~ Seq.caseSingle) ~ Stats.numbers
        (v$size != self$names$size) ~ if { panic { "説明変数は " + self$names$size + " 個ですが、" + v$size + " 個渡されました" } }
        1.0 ~ v$prepend ~ collect
    }
    // 予測値。x は数か、説明変数が 2 つ以上なら数の Seq
    let predict: { x, self | (self$coefficients, x ~ self$point) ~ Stats.dot }
    // 予測値と、新しい観測値の予測区間: [予測値, 下限, 上限]
    let predictRange: { x, level, self |
        let v@Seq<Double>: x ~ self$point
        let y: x ~ self$predict
        let h: (v, self$inverse$map { row | (row, v) ~ Stats.dot } ~ collect) ~ Stats.dot
        let w: ((level, self$df ~ toDouble) ~ Stats.tQuantile) * self$sigma * ((1.0 + h) ~ Stats.M.sqrt)
        (y, y - w, y + w) ~ seq
    }

    // ---------- 表示 ----------

    let summary: { self |
        let N: Stats.number
        let se@Seq<Double>: self$standardErrors
        let t@Seq<Double>: self$tValues
        let p@Seq<Double>: self$pValues
        let head@Seq<String>: ("", "係数", "標準誤差", "t 値", "p 値", "   ") ~ seq
        let body: self$terms$mapIndexed { i, name |
            (name, (self$coefficients#i) ~ N, (se#i) ~ N, (t#i) ~ N, (p#i) ~ Stats.pNumber, (3, (p#i) ~ Stats.stars) ~ Stats.padRight) ~ seq
        }
        (self$names$size = 1 ~ if { "単回帰: " } { "重回帰: " }) + self$response + " ~ " + (" + " ~ self$names$join) + "\n" +
        "行数 " + self$n + (self$dropped > 0 ~ if { "（数でない値のある " + self$dropped + " 行を除いた）" } { "" }) + "\n\n" +
        ((head ~ body$prepend) ~ Stats.align) + "\n" +
        "*** p < 0.001、** p < 0.01、* p < 0.05\n\n" +
        "決定係数 " + (self$r2 ~ N) + "、自由度調整済み " + (self$adjustedR2 ~ N) + "\n" +
        "残差の標準誤差 " + (self$sigma ~ N) + "（自由度 " + self$df + "）\n" +
        "F 値 " + (self$f ~ N) + "（自由度 " + self$names$size + ", " + self$df + "）、p 値 " + (self$fP ~ Stats.pNumber)
    }
    let show: { self | self$summary ~ outln; self }

    // 単回帰なら散布図と回帰直線。重回帰なら、予測値と実際の値（直線に近いほど、よくあてはまっている）
    let chart: { self |
        self$names$size = 1 ~ if {
            (self$xs#0, self$ys) ~ Chart.scatter ~ (self$names#0 ~ Chart.xLabel) ~ (self$response ~ Chart.yLabel) ~
                ((self$intercept, self$slope) ~ Chart.refLine)
        } {
            (self$fitted, self$ys) ~ Chart.scatter ~ ("予測値" ~ Chart.xLabel) ~ (self$response ~ Chart.yLabel) ~
                ((0.0, 1.0) ~ Chart.refLine)
        }
    }
    // 予測値と残差。形が見えなければ、直線のあてはめに無理がない
    let residualChart: { self |
        (self$fitted, self$residuals) ~ Chart.scatter ~ ("予測値" ~ Chart.xLabel) ~ ("残差" ~ Chart.yLabel) ~ ((0.0, 0.0) ~ Chart.refLine)
    }
}
