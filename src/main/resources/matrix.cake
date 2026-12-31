// 行列（要素は Double）と線形代数。use `matrix` で使う。
//
//   let a: [| 1, 2; 3, 4 |]                行は ; で区切る
//   a * a + 2 * a - -a                     行列の積、和、差、数との掛け算と割り算
//   (1, 0) ~ a$at                          2 行目の 1 列目（番号は 0 から）
//   a$det、a$inverse、b ~ a$solve          行列式、逆行列、連立方程式 a * x = b
//   a$lu、a$qr、a$svd、a$eigen、a$cholesky 分解
//
// match では、要素、行数、列数で場合分けできる。
//   m ~ match {
//       [| a, b; c, d |] => a * d - b * c  2 行 2 列
//       [| n x n |]      => …              正方行列（同じ名前は、等しいときだけ合う）
//       [| 1 x c |]      => …              1 行の行列
//       [| r x c |]      => …              どの行列でも
//   }
//
// 逆行列のように、行列によっては存在しないものは Maybe.Null を返す。大きさの合わない計算はエラーにする。

// 数の扱い
namespace Linear {

    let M: java.lang.Math
    let epsilon: (2.0, -52.0) ~ M.pow

    let number<Double>: { v | v }
    let number<Int>: { v | v ~ toDouble }
    let number<Long>: { v | v ~ toDouble }
    let number<Float>: { v | v ~ toDouble }
    let number<_>: { v | panic { "行列の要素が数ではありません: " + v } }

    let total@Seq<Double> -> Double: { xs |
        var s: 0.0
        xs ~ for { x | s: s + x }
        s
    }
    // 行数と列数が、行列の大きさとして使えるか
    let checkSize: { r@Int, c@Int |
        (r < 1) || (c < 1) ~ if { panic { "行列には 1 行 1 列以上が必要です: " + r + "x" + c } }
        ((r ~ toLong) * (c ~ toLong) > (2147483647 ~ toLong)) ~ if { panic { "行列が大きすぎます: " + r + "x" + c } }
    }
    // 番号 i が 0 以上 n 未満か
    let checkIndex: { what@String, i@Int, n@Int |
        (i < 0) || (i >= n) ~ if { panic { what + "の番号が範囲の外です: " + i + "（0 から " + (n - 1) + " まで）" } }
    }
    let square: { m@_ | m$isSquare ~ if { unit } { panic { "正方行列ではありません: " + m$shape } } }

    // 表示する数: 整数は小数点なし、ほかは有効数字 6 桁（整数の部分は切り捨てない）
    let text@Double -> String: { v |
        v$isNaN || v$isInfinite ~ if { v ~ str } {
            let whole: { x@Double | (x = (x ~ M.rint)) && ((x ~ M.abs) < 1000000000000000.0) }
            v ~ whole ~ if { (v ~ toLong) ~ str } {
                let digits: (6, ((v ~ M.abs ~ M.log10) ~ M.floor ~ toInt) + 1) ~ M.max<Int, Int>
                let r@Double: ((digits ~ java.math.MathContext<Int>) ~ (v ~ java.math.BigDecimal<Double>)$round)$doubleValue
                r ~ whole ~ if { (r ~ toLong) ~ str } { r ~ str }
            }
        }
    }
}

let Matrix: [rows@Int, cols@Int, values@Seq<Double>] {

    // ============================================================
    // 作る
    // ============================================================

    // 行数、列数、行ごとに並べた要素から
    let ofValues@Int -> Int -> Seq<_> -> Self: { r, c, xs |
        let v: xs$map { x | x ~ Linear.number } ~ collect
        (r, c) ~ Linear.checkSize
        (v$size != r * c) ~ if { panic { "行列の大きさが合いません: " + r + " 行 " + c + " 列に、要素が " + v$size + " 個あります" } }
        (r, c, v) ~ Self
    }
    // 行の Seq、列の Seq から: #(#(1, 2), #(3, 4)) ~ Matrix.ofRows
    let ofRows@Seq<_> -> Self: { xs |
        let rs: xs$map { r | (r ~ Seq.caseSingle) ~ collect } ~ collect
        rs$isEmpty ~ if { panic { "行列には 1 行以上が必要です" } }
        let c@Int: (rs#0)$size
        ({ r | r$size = c } ~ rs$all) ~ if { unit } { panic { "行の長さがそろっていません: " + ((rs$map { r | r$size } ~ collect) ~ str) } }
        (rs$size, c, rs$flatMap { r | r } ~ collect) ~ ofValues
    }
    let ofColumns@Seq<_> -> Self: { xs | (xs ~ ofRows)$transpose }
    // 1 行、1 列の行列
    let row@Seq<_> -> Self: { xs | let v: xs ~ collect; (1, v$size, v) ~ ofValues }
    let column@Seq<_> -> Self: { xs | let v: xs ~ collect; (v$size, 1, v) ~ ofValues }
    // 要素を { 行の番号, 列の番号 | 値 } で決める
    let generate@Int -> Int -> Function -> Self: { r, c, f |
        (r, c) ~ Linear.checkSize
        (r, c, (0..<r * c)$map { k | (k / c, k % c) ~ f }) ~ ofValues
    }
    let filled@Int -> Int -> Double -> Self: { r, c, v | (r, c, { i, j | v }) ~ generate }
    let zeros@Int -> Int -> Self: { r, c | (r, c, 0.0) ~ filled }
    let ones@Int -> Int -> Self: { r, c | (r, c, 1.0) ~ filled }
    let identity@Int -> Self: { n | (n, n, { i, j | i = j ~ if { 1.0 } { 0.0 } }) ~ generate }
    // 対角成分から
    let diagonal@Seq<_> -> Self: { xs |
        let v: xs ~ collect
        (v$size, v$size, { i, j | i = j ~ if { (v#i) ~ Linear.number } { 0.0 } }) ~ generate
    }

    // ============================================================
    // 演算子
    // ============================================================

    @Add { impl let add: { o, self | (o, "足し算", { x@Double, y@Double | x + y }) ~ self$zipWith } }
    @Sub { impl let sub: { o, self | (o, "引き算", { x@Double, y@Double | x - y }) ~ self$zipWith } }
    @Eq {
        impl let eq: { o, self |
            let a@Seq<Double>: self$values
            let b@Seq<Double>: o$values
            (self$rows = o$rows) && (self$cols = o$cols) && ({ k | (a#k) = (b#k) } ~ (0..<a$size)$all)
        }
    }
    @AutoHash
    @Neg { impl let neg: { self | self$map { x | 0.0 - x } } }
    @Scale {
        impl let scale: { k, self | self$map { x | x * k } }
        impl let unscale: { k, self | self$map { x | x / k } }
    }
    @Mul {
        impl let mul: { o, self |
            (self$cols != o$rows) ~ if { panic { "掛け算できない大きさです: " + self$shape + " と " + o$shape } }
            let n: self$cols
            let a@Seq<Double>: self$values
            let b@Seq<Double>: o$transpose$values
            (self$rows, o$cols, { i@Int, j@Int |
                var s: 0.0
                n ~ repeat { k | s: s + (a#(i * n + k)) * (b#(j * n + k)) }
                s
            }) ~ generate
        }
    }

    // ============================================================
    // 要素と形
    // ============================================================

    let shape: { self | $rows + "x" + $cols }
    let isSquare: { self | $rows = $cols }
    let at@Int -> Int -> Self -> Double: { i, j, self |
        (i >= 0) && (i < $rows) && (j >= 0) && (j < $cols) ~ if { unit } { panic { "範囲の外です: (" + i + ", " + j + ")（大きさは " + self$shape + "）" } }
        self$values#(i * self$cols + j)
    }
    // i 行目と j 列目の要素（番号は 0 から）
    let rowAt@Int -> Self -> Seq<Double>: { i, self |
        ("行", i, self$rows) ~ Linear.checkIndex
        (0..<$cols)$map { j | (i, j) ~ self$at } ~ collect
    }
    let colAt@Int -> Self -> Seq<Double>: { j, self |
        ("列", j, self$cols) ~ Linear.checkIndex
        (0..<$rows)$map { i | (i, j) ~ self$at } ~ collect
    }
    let toRows: { self | (0..<$rows)$map { i | i ~ self$rowAt } ~ collect }
    let toColumns: { self | (0..<$cols)$map { j | j ~ self$colAt } ~ collect }
    let diagonalValues: { self | (0..<(($rows, $cols) ~ Linear.M.min<Int, Int>))$map { i | (i, i) ~ self$at } ~ collect }

    let transpose@Self -> Self: { self |
        let v@Seq<Double>: $values
        let c: $cols
        ($cols, $rows, { i@Int, j@Int | v#(j * c + i) }) ~ generate
    }
    // 各要素を変える
    let map@Function -> Self -> Self: { f, self | (self$rows, self$cols, self$values$map { x | x ~ f }) ~ ofValues }
    // { 行の番号, 列の番号, 値 | 新しい値 }
    let mapIndexed@Function -> Self -> Self: { f, self | (self$rows, self$cols, { i, j | (i, j, (i, j) ~ self$at) ~ f }) ~ generate }
    // 同じ大きさの行列どうしの、要素ごとの計算
    let zipWith@Self -> String -> Function -> Self -> Self: { o, what, f, self |
        (self$rows = o$rows) && (self$cols = o$cols) ~ if { unit } { panic { what + "のできない大きさです: " + self$shape + " と " + o$shape } }
        let b@Seq<Double>: o$values
        let a@Seq<Double>: self$values
        (self$rows, self$cols, (0..<a$size)$map { k | (a#k, b#k) ~ f }) ~ ofValues
    }
    // 要素ごとの積
    let hadamard@Self -> Self -> Self: { o, self | (o, "要素ごとの積", { x@Double, y@Double | x * y }) ~ self$zipWith }

    // 1 つの要素だけを変えたコピー
    let with@Int -> Int -> Double -> Self -> Self: { i, j, v, self |
        (i, j) ~ self$at
        ({ a, b, x | (a = i) && (b = j) ~ if { v } { x } }) ~ self$mapIndexed
    }
    // (i, j) から h 行 w 列を切り出す
    let block@Int -> Int -> Int -> Int -> Self -> Self: { i, j, h, w, self |
        ("行", i, self$rows) ~ Linear.checkIndex
        ("列", j, self$cols) ~ Linear.checkIndex
        (h, w) ~ Linear.checkSize
        (h > self$rows - i) || (w > self$cols - j) ~ if {
            panic { "切り出す範囲が行列からはみ出しています: (" + i + ", " + j + ") から " + h + "x" + w + "（大きさは " + self$shape + "）" }
        }
        (h, w, { a@Int, b@Int | (i + a, j + b) ~ self$at }) ~ generate
    }
    // i 行目と j 列目を除いたもの（2 行 2 列以上の行列で使える）
    let without@Int -> Int -> Self -> Self: { i, j, self |
        ("行", i, self$rows) ~ Linear.checkIndex
        ("列", j, self$cols) ~ Linear.checkIndex
        (self$rows < 2) || (self$cols < 2) ~ if { panic { "行と列を除くと何も残りません（大きさは " + self$shape + "）" } }
        (self$rows - 1, self$cols - 1, { a@Int, b@Int | (a < i ~ if { a } { a + 1 }, b < j ~ if { b } { b + 1 }) ~ self$at }) ~ generate
    }
    // b ~ a$beside は a の右に b、b ~ a$above は a の下に b をつなぐ
    let beside@Self -> Self -> Self: { o, self |
        (self$rows != o$rows) ~ if { panic { "横につなげない大きさです: " + self$shape + " と " + o$shape } }
        (self$rows, self$cols + o$cols, { i@Int, j@Int | j < self$cols ~ if { (i, j) ~ self$at } { (i, j - self$cols) ~ o$at } }) ~ generate
    }
    let above@Self -> Self -> Self: { o, self |
        (self$cols != o$cols) ~ if { panic { "縦につなげない大きさです: " + self$shape + " と " + o$shape } }
        (self$rows + o$rows, self$cols, { i@Int, j@Int | i < self$rows ~ if { (i, j) ~ self$at } { (i - self$rows, j) ~ o$at } }) ~ generate
    }
    let kronecker@Self -> Self -> Self: { o, self |
        (self$rows, o$rows) ~ Linear.checkSize       // 行数や列数の掛け算があふれないか
        (self$cols, o$cols) ~ Linear.checkSize
        (self$rows * o$rows, self$cols * o$cols, { i@Int, j@Int |
            ((i / o$rows, j / o$cols) ~ self$at) * ((i % o$rows, j % o$cols) ~ o$at)
        }) ~ generate
    }

    // ============================================================
    // 1 つの数にまとめる
    // ============================================================

    let sum@Self -> Double: { self | $values ~ Linear.total }
    let rowSums: { self | self$toRows$map { r | r ~ Linear.total } ~ collect }
    let colSums: { self | self$toColumns$map { r | r ~ Linear.total } ~ collect }
    let colMeans: { self | self$colSums$map { s | s / self$rows } ~ collect }
    let trace@Self -> Double: { self | self ~ Linear.square; self$diagonalValues ~ Linear.total }
    // 要素ごとの積の和（1 列の行列どうしなら内積）
    let dot@Self -> Self -> Double: { o, self | (o ~ self$hadamard)$sum }
    // 要素の 2 乗の和の平方根
    let norm@Self -> Double: { self | (self ~ self$dot) ~ Linear.M.sqrt }
    // 絶対値のいちばん大きい要素の、絶対値
    let maxAbs@Self -> Double: { self |
        var m: 0.0
        $values ~ for { v | m: (m, v ~ Linear.M.abs) ~ Linear.M.max }
        m
    }
    // どの要素の差も eps 以下か
    let near@Double -> Self -> Self -> Bool: { eps, o, self |
        (self$rows = o$rows) && (self$cols = o$cols) && ((self - o)$maxAbs <= eps)
    }
    let isSymmetric@Self -> Bool: { self | self$isSquare && ((Linear.epsilon * 8.0 * self$maxAbs, self$transpose) ~ self$near) }

    // 列どうしの共分散（行がデータの 1 件。行数 - 1 で割る）
    let covariance@Self -> Self: { self |
        ($rows < 2) ~ if { panic { "共分散には 2 行以上が必要です" } }
        let means@Seq<Double>: self$colMeans
        let c: self$mapIndexed { i, j, x | x - (means#j) }
        c$transpose * c / (self$rows - 1)
    }

    // ============================================================
    // 分解の計算
    // ============================================================

    // 計算の途中で書きかえる行列
    let Work: [rows@Int, cols@Int, cells@Builder] {
        let get@Int -> Int -> Self -> Double: { i, j, self | (i * self$cols + j) ~ self$cells$get }
        let put@Int -> Int -> Double -> Self -> Unit: { i, j, v, self | (i * self$cols + j, v) ~ self$cells$set; unit }
        // a 行目と b 行目を入れかえる
        let swap@Int -> Int -> Self -> Unit: { a, b, self |
            self$cols ~ repeat { j |
                let t@Double: (a, j) ~ self$get
                (a, j, (b, j) ~ self$get) ~ self$put
                (b, j, t) ~ self$put
            }
        }
        let matrix@Self -> Matrix: { self | (self$rows, self$cols, self$cells$build) ~ Matrix.ofValues }
    }
    let work@Matrix -> Work: { m | (m$rows, m$cols, m$values ~ Builder) ~ Work }

    // 上三角行列 u について、u * y = x の y（x を書きかえる）
    let backSubstitute@Matrix -> Work -> Matrix: { u, x |
        let n: x$rows
        x$cols ~ repeat { k |
            n ~ repeat { step |
                let i: n - 1 - step
                var s: (i, k) ~ x$get
                step ~ repeat { t | s: s - ((i, i + 1 + t) ~ u$at) * ((i + 1 + t, k) ~ x$get) }
                (i, k, s / ((i, i) ~ u$at)) ~ x$put
            }
        }
        x$matrix
    }

    // ---------- LU 分解（行を入れかえる）----------

    // 元の行列の order#i 行目が、lower * upper の i 行目になる
    let LU: [lower@Matrix, upper@Matrix, order@Seq<Int>, sign@Int, singular@Bool] {
        // permutation * a = lower * upper
        let permutation@Self -> Matrix: { self |
            let o@Seq<Int>: self$order
            (o$size, o$size, { i@Int, j@Int | (o#i) = j ~ if { 1.0 } { 0.0 } }) ~ Matrix.generate
        }
        let det@Self -> Double: { self |
            var d: self$sign ~ toDouble
            self$upper$diagonalValues ~ for { x | d: d * x }
            d
        }
        let solve@Matrix -> Self -> Matrix?: { b, self |
            let n: self$order$size
            (b$rows != n) ~ if { panic { "右辺の行数が合いません: " + n + " 行が必要ですが、" + b$shape + " です" } }
            self$singular ~ if { Maybe.Null } {
                let x: (n, b$cols) ~ Matrix.zeros ~ work
                let o@Seq<Int>: self$order
                b$cols ~ repeat { k |
                    n ~ repeat { i |
                        var s: (o#i, k) ~ b$at
                        i ~ repeat { j | s: s - ((i, j) ~ self$lower$at) * ((j, k) ~ x$get) }
                        (i, k, s) ~ x$put
                    }
                }
                ((self$upper, x) ~ backSubstitute) ~ Maybe.Value
            }
        }
    }
    let decomposeLU@Matrix -> LU: { m |
        m ~ Linear.square
        let n: m$rows
        let a: m ~ work
        let order: (0..<n) ~ Builder
        var sign: 1
        var singular: false
        let limit: n * Linear.epsilon * m$maxAbs
        n ~ repeat { k |
            // 絶対値のいちばん大きい行を k 行目に持ってくる
            var p: k
            (k..<n) ~ for { i | (((i, k) ~ a$get) ~ Linear.M.abs) > (((p, k) ~ a$get) ~ Linear.M.abs) ~ if { p: i } }
            (p != k) ~ if {
                (p, k) ~ a$swap
                let t: order#p
                (p, order#k) ~ order$set
                (k, t) ~ order$set
                sign: 0 - sign
            }
            let pivot: (k, k) ~ a$get
            ((pivot ~ Linear.M.abs) <= limit) ~ if { singular: true }
            (pivot != 0.0) ~ if {
                (n - k - 1) ~ repeat { t |
                    let i: k + 1 + t
                    let f: ((i, k) ~ a$get) / pivot
                    (i, k, f) ~ a$put
                    (n - k - 1) ~ repeat { u |
                        let j: k + 1 + u
                        (i, j, ((i, j) ~ a$get) - f * ((k, j) ~ a$get)) ~ a$put
                    }
                }
            }
        }
        (
            (n, n, { i@Int, j@Int | i = j ~ if { 1.0 } { i > j ~ if { (i, j) ~ a$get } { 0.0 } } }) ~ Matrix.generate,
            (n, n, { i@Int, j@Int | i <= j ~ if { (i, j) ~ a$get } { 0.0 } }) ~ Matrix.generate,
            order$build, sign, singular
        ) ~ LU
    }

    // ---------- QR 分解（ハウスホルダー変換）----------

    // a = q * r。q の列は長さ 1 で互いに直交し、r は対角成分が 0 以上の上三角行列
    let QR: [q@Matrix, r@Matrix] {
        let solve@Matrix -> Self -> Matrix?: { b, self |
            (b$rows != self$q$rows) ~ if { panic { "右辺の行数が合いません: " + self$q$rows + " 行が必要ですが、" + b$shape + " です" } }
            let d@Seq<Double>: self$r$diagonalValues
            let limit: self$q$rows * Linear.epsilon * self$r$maxAbs
            ({ x | x <= limit } ~ d$any) ~ if { Maybe.Null } {
                ((self$r, (self$q$transpose * b) ~ work) ~ backSubstitute) ~ Maybe.Value
            }
        }
    }
    let decomposeQR@Matrix -> QR: { m |
        let h: m$rows
        let n: m$cols
        (h < n) ~ if { panic { "QR 分解には、行数が列数以上の行列が必要です: " + m$shape } }
        let a: m ~ work
        let mirrors: unit ~ Builder        // 鏡映のベクトル（k 番目は k 行目から下）
        // w の j 列目を、ベクトル v（k 行目から下）で鏡映する
        let reflect: { v@Seq<Double>, k@Int, w@Work, j@Int |
            var s: 0.0
            v$size ~ repeat { i | s: s + (v#i) * ((k + i, j) ~ w$get) }
            v$size ~ repeat { i | (k + i, j, ((k + i, j) ~ w$get) - 2.0 * s * (v#i)) ~ w$put }
        }
        n ~ repeat { k |
            let x@Seq<Double>: (k..<h)$map { i | (i, k) ~ a$get } ~ collect
            let size: x ~ lengthOf
            let first: (x#0) + ((x#0) < 0.0 ~ if { 0.0 - size } { size })
            let u@Seq<Double>: x$mapIndexed { i, e | i = 0 ~ if { first } { e } } ~ collect
            let us: u ~ lengthOf
            let v@Seq<Double>: u$map { e | us = 0.0 ~ if { 0.0 } { e / us } } ~ collect
            (n - k) ~ repeat { t | (v, k, a, k + t) ~ reflect }
            v ~ mirrors$add
        }
        let q: (h, n, { i@Int, j@Int | i = j ~ if { 1.0 } { 0.0 } }) ~ Matrix.generate ~ work
        n ~ repeat { t |
            let k: n - 1 - t
            let v@Seq<Double>: mirrors#k
            n ~ repeat { j | (v, k, q, j) ~ reflect }
        }
        // r の対角成分を 0 以上にそろえる
        let signs@Seq<Double>: (0..<n)$map { k | ((k, k) ~ a$get) < 0.0 ~ if { -1.0 } { 1.0 } } ~ collect
        (
            (h, n, { i@Int, j@Int | ((i, j) ~ q$get) * (signs#j) }) ~ Matrix.generate,
            (n, n, { i@Int, j@Int | i <= j ~ if { ((i, j) ~ a$get) * (signs#i) } { 0.0 } }) ~ Matrix.generate
        ) ~ QR
    }
    let lengthOf@Seq<Double> -> Double: { v |
        // 桁あふれを防ぐため、いちばん大きい値で割ってから計算する
        var m: 0.0
        v ~ for { x | m: (m, x ~ Linear.M.abs) ~ Linear.M.max }
        m = 0.0 ~ if { 0.0 } {
            var s: 0.0
            v ~ for { x | s: s + (x / m) * (x / m) }
            m * (s ~ Linear.M.sqrt)
        }
    }

    // ---------- コレスキー分解 ----------

    let decomposeCholesky@Matrix -> Matrix?: { m |
        m ~ Linear.square
        let n: m$rows
        let l: (n, n) ~ Matrix.zeros ~ work
        var ok: m$isSymmetric
        let limit: n * Linear.epsilon * m$maxAbs
        n ~ repeat { j |
            ok ~ if {
                var d: (j, j) ~ m$at
                j ~ repeat { k | d: d - ((j, k) ~ l$get) * ((j, k) ~ l$get) }
                (d <= limit) ~ if { ok: false } {
                    let root: d ~ Linear.M.sqrt
                    (j, j, root) ~ l$put
                    (n - j - 1) ~ repeat { t |
                        let i: j + 1 + t
                        var s: (i, j) ~ m$at
                        j ~ repeat { k | s: s - ((i, k) ~ l$get) * ((j, k) ~ l$get) }
                        (i, j, s / root) ~ l$put
                    }
                }
            }
        }
        ok ~ if { l$matrix }
    }

    // ---------- 対称行列の固有値（ヤコビ法）----------

    // values は大きい順の固有値、vectors の k 列目は k 番目の固有ベクトル（長さ 1）
    let Eigen: [values@Seq<Double>, vectors@Matrix]

    // 2 つの列を直交させる回転 [cos, sin]。a と b は対角成分、c はその間の成分
    let rotation@Double -> Double -> Double -> Seq<Double>: { a, b, c |
        let z: (b - a) / (2.0 * c)
        let t: (z < 0.0 ~ if { -1.0 } { 1.0 }) / ((z ~ Linear.M.abs) + ((z, 1.0) ~ Linear.M.hypot))
        let cs: 1.0 / ((t, 1.0) ~ Linear.M.hypot)
        #(cs, cs * t) ~ collect
    }
    // w の p 列目と q 列目を回す
    let rotateColumns: { w@Work, p@Int, q@Int, r@Seq<Double> |
        w$rows ~ repeat { i |
            let x: (i, p) ~ w$get
            let y: (i, q) ~ w$get
            (i, p, (r#0) * x - (r#1) * y) ~ w$put
            (i, q, (r#1) * x + (r#0) * y) ~ w$put
        }
    }
    // 値の大きい順に並べた番号
    let descending@Seq<Double> -> Seq<Int>: { v | ({ i | -(v#i) } ~ (0..<v$size)$sortBy) ~ collect }
    // 絶対値のいちばん大きい成分が正になるように、列ごとの符号を決める
    let columnSigns@Matrix -> Seq<Double>: { m |
        m$toColumns$map { c |
            var best: 0.0
            c ~ for { x | ((x ~ Linear.M.abs) > (best ~ Linear.M.abs) + 0.000000000001) ~ if { best: x } }
            best < 0.0 ~ if { -1.0 } { 1.0 }
        } ~ collect
    }

    let decomposeSymmetric@Matrix -> Eigen: { m |
        m$isSymmetric ~ if { unit } { panic { "対称行列ではないので、固有値を計算できません" } }
        let n: m$rows
        let a: m ~ work
        let v: n ~ Matrix.identity ~ work
        let limit: Linear.epsilon * m$norm
        var sweeps: 0
        loop {
            var changed: false
            n ~ repeat { p |
                (n - p - 1) ~ repeat { t |
                    let q: p + 1 + t
                    let c: (p, q) ~ a$get
                    ((c ~ Linear.M.abs) > limit * 0.01) ~ if {
                        changed: true
                        let r: ((p, p) ~ a$get, (q, q) ~ a$get, c) ~ rotation
                        (a, p, q, r) ~ rotateColumns
                        // 行も同じように回す
                        n ~ repeat { j |
                            let x: (p, j) ~ a$get
                            let y: (q, j) ~ a$get
                            (p, j, (r#0) * x - (r#1) * y) ~ a$put
                            (q, j, (r#1) * x + (r#0) * y) ~ a$put
                        }
                        (v, p, q, r) ~ rotateColumns
                    }
                }
            }
            sweeps: sweeps + 1
            changed && (sweeps < 60)
        }
        let d@Seq<Double>: (0..<n)$map { i | (i, i) ~ a$get } ~ collect
        let o: d ~ descending
        let sorted: (n, n, { i@Int, j@Int | (i, o#j) ~ v$get }) ~ Matrix.generate
        let s: sorted ~ columnSigns
        (o$map { i | d#i } ~ collect, sorted$mapIndexed { i, j, x | x * (s#j) }) ~ Eigen
    }

    // ---------- 特異値分解（片側ヤコビ法）----------

    // a = u * （values を対角に並べた行列）* v の転置。values は大きい順
    let SVD: [u@Matrix, values@Seq<Double>, v@Matrix] {
        // 0 とみなす特異値の上限
        let limit@Self -> Double: { self | ((self$u$rows, self$v$rows) ~ Linear.M.max<Int, Int>) * Linear.epsilon * (self$values#0) }
        let rank@Self -> Int: { self |
            let l: self$limit
            ({ s | s > l } ~ self$values$filter)$size
        }
        let pseudoInverse@Self -> Matrix: { self |
            let l: self$limit
            let inv: (self$values$map { s | s > l ~ if { 1.0 / s } { 0.0 } } ~ collect) ~ Matrix.diagonal
            self$v * inv * self$u$transpose
        }
    }
    let decomposeSVD@Matrix -> SVD: { m |
        m$rows < m$cols ~ if {
            let s: m$transpose ~ decomposeSVD
            (s$v, s$values, s$u) ~ SVD
        } {
            let h: m$rows
            let n: m$cols
            let a: m ~ work
            let v: n ~ Matrix.identity ~ work
            let dotColumns: { p@Int, q@Int |
                var s: 0.0
                h ~ repeat { i | s: s + ((i, p) ~ a$get) * ((i, q) ~ a$get) }
                s
            }
            let tiny: (Linear.epsilon * m$norm) * (Linear.epsilon * m$norm)
            var sweeps: 0
            loop {
                var changed: false
                n ~ repeat { p |
                    (n - p - 1) ~ repeat { t |
                        let q: p + 1 + t
                        let x@Double: (p, p) ~ dotColumns
                        let y@Double: (q, q) ~ dotColumns
                        let c@Double: (p, q) ~ dotColumns
                        ((c ~ Linear.M.abs) > Linear.epsilon * ((x * y) ~ Linear.M.sqrt)) && ((c ~ Linear.M.abs) > tiny) ~ if {
                            changed: true
                            let r: (x, y, c) ~ rotation
                            (a, p, q, r) ~ rotateColumns
                            (v, p, q, r) ~ rotateColumns
                        }
                    }
                }
                sweeps: sweeps + 1
                changed && (sweeps < 60)
            }
            let w: a$matrix
            let sizes@Seq<Double>: w$toColumns$map { c | c ~ lengthOf } ~ collect
            let o: sizes ~ descending
            let values@Seq<Double>: o$map { i | sizes#i } ~ collect
            let small: h * Linear.epsilon * (values#0)
            // u の列。特異値が 0 の列は、ほかの列と直交するベクトルで埋める
            let columns: unit ~ Builder
            n ~ repeat { k |
                let s: values#k
                (s > small) && (s > 0.0) ~ if { ((o#k) ~ w$colAt)$map { x | x / s } ~ collect ~ columns$add } { ((columns$build, h) ~ orthogonal) ~ columns$add }
            }
            let right: (n, n, { i@Int, j@Int | (i, o#j) ~ v$get }) ~ Matrix.generate
            let signs: right ~ columnSigns
            (
                (columns$build ~ Matrix.ofColumns)$mapIndexed { i, j, x | x * (signs#j) },
                values,
                right$mapIndexed { i, j, x | x * (signs#j) }
            ) ~ SVD
        }
    }
    // 長さ h で、columns のどれとも直交する、長さ 1 のベクトル
    let orthogonal: { columns@Seq<Seq<Double>>, h@Int |
        let enough: 0.5 / ((h ~ toDouble) ~ Linear.M.sqrt)
        var found@Seq<Double>: seq
        var k: 0
        loop {
            var x@Seq<Double>: (0..<h)$map { i | i = k ~ if { 1.0 } { 0.0 } } ~ collect
            2 ~ repeat { again |
                columns ~ for { c |
                    var s: 0.0
                    h ~ repeat { i | s: s + (c#i) * (x#i) }
                    let before: x
                    let amount: s
                    x: (0..<h)$map { i | (before#i) - amount * (c#i) } ~ collect
                }
            }
            let size: x ~ lengthOf
            let final: x
            (size > enough) ~ if { found: final$map { e | e / size } ~ collect }
            k: k + 1
            found$isEmpty && (k < h)
        }
        found
    }

    // ============================================================
    // 線形代数
    // ============================================================

    // 行列式
    let det@Self -> Double: { self |
        self ~ match {
            [| a |] => a
            [| a, b; c, d |] => a * d - b * c
            [| n x n |] => self$lu$det
            [| r x c |] => panic { "正方行列ではありません: " + r + "x" + c }
        }
    }
    // n 乗。負なら逆行列の n 乗
    let power@Int -> Self -> Self: { n, self |
        self ~ Linear.square
        var result@Matrix: self$rows ~ identity
        var base@Matrix: n < 0 ~ if { self$inverse ? (panic { "逆行列がないので、負の数で累乗できません" }) } { self }
        var k: n
        loop {
            (k % 2 != 0) ~ if { result: result * base }
            k: k / 2
            (k != 0) ~ if { base: base * base }
            k != 0
        }
        result
    }
    // 逆行列。なければ Maybe.Null
    let inverse@Self -> Self?: { self | (self$rows ~ identity) ~ self$solve }
    // self * x = b の x（b は 1 列以上の行列）。1 つに決まらなければ Maybe.Null
    let solve@Self -> Self -> Self?: { b, self | b ~ self$lu$solve }
    // self * x が b にいちばん近くなる x（最小二乗法）。1 つに決まらなければ Maybe.Null
    let leastSquares@Self -> Self -> Self?: { b, self | b ~ self$qr$solve }

    let lu: { self | self ~ decomposeLU }
    let qr: { self | self ~ decomposeQR }
    let svd: { self | self ~ decomposeSVD }
    // 対称行列の固有値と固有ベクトル
    let eigen: { self | self ~ decomposeSymmetric }
    // self = l * l の転置 となる下三角行列。正定値の対称行列でなければ Maybe.Null
    let cholesky@Self -> Self?: { self | self ~ decomposeCholesky }

    let rank@Self -> Int: { self | self$svd$rank }
    // 条件数（大きいほど、連立方程式の答えの誤差が大きくなる）
    let condition@Self -> Double: { self | let s@Seq<Double>: self$svd$values; (s#0) / (s#(s$size - 1)) }
    // 一般逆行列（どの行列にもある）
    let pseudoInverse@Self -> Self: { self | self$svd$pseudoInverse }

    // ============================================================
    // 表示
    // ============================================================

    // [| 1, 2; 3, 4 |] の記法で、列をそろえて書く。大きすぎるものは大きさだけ
    @Show {
        impl let show: { self |
            ($rows > 30) || ($cols > 30) ~ if { "[| " + $rows + " x " + $cols + " |]" } {
                let cells: self$toRows$map { r | r$map { v | v ~ Linear.text } ~ collect } ~ collect
                let widths: (0..<self$cols)$map { j | (cells$map { r | (r#j)$length })$max ? 0 } ~ collect
                let lines: cells$map { r | ", " ~ (r$mapIndexed { j, s | (((widths#j) - s$length) ~ " "$repeat) + s })$join }
                "[| " + ((";\n   " ~ lines$join)) + " |]"
            }
        }
    }
}
