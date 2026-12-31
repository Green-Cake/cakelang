// 乱数
//
//   let r: 7 ~ Random.of            同じ種（7）からは、いつも同じ値になる
//   let r: unit ~ Random.fresh      動かすたびに違う値になる
//
//   (1, 6) ~ r$int                  1 以上 6 以下の整数
//   1000 ~ r$values                 0 以上 1 未満の数を 1000 個
//   xs ~ r$shuffle                  並べ替え
//
// Random は変更できない値なので、同じ r からは何度でも同じ結果になる。
// 別の結果がほしいときは r$next を使う: r$value、r$next$value、r$next$next$value、…

use `math`

let Random: [state@Long] {

    let of@Int -> Self: { seed | (seed ~ toLong) ~ Self }
    let fresh@Unit -> Self: { u | (unit ~ java.lang.System.nanoTime) ~ Self }

    let next@Self -> Self: { self | ($state + -7046029254386353131L) ~ Self }    // SplittableRandom と同じ間隔
    // n 番目の枝。枝どうしは別々の乱数になる
    let branch@Int -> Self -> Self: { n, self | ((($state + (n ~ toLong)) ~ mixed) ~ mixed) ~ Self }

    // ---------- 1 つの値 ----------

    let value@Self -> Double: { self | ($state ~ java.util.SplittableRandom<Long>)$nextDouble<> }     // 0 以上 1 未満
    let between@Double -> Double -> Self -> Double: { low, high, self | low + self$value * (high - low) }
    // low 以上 high 以下（両端を含む）
    let int@Int -> Int -> Self -> Int: { low, high, self |
        (low, high) ~ checkRange
        ((low ~ toLong, (high ~ toLong) + 1L) ~ ($state ~ java.util.SplittableRandom<Long>)$nextLong<Long, Long>) ~ toInt
    }
    // 確率 p で true
    let chance@Double -> Self -> Bool: { p, self | self$value < p }
    // 平均 0、標準偏差 1 の正規分布
    let normal@Self -> Double: { self | self$source$nextGaussian<> }

    // ---------- n 個の値 ----------

    let values@Int -> Self -> Seq<Double>: { n, self |
        let s: self$source
        { i@Int | s$nextDouble<> } ~ (0..<n)$map ~ collect
    }
    let ints@Int -> Int -> Int -> Self -> Seq<Int>: { n, low, high, self |
        (low, high) ~ checkRange
        let s: self$source
        { i@Int | ((low ~ toLong, (high ~ toLong) + 1L) ~ s$nextLong<Long, Long>) ~ toInt } ~ (0..<n)$map ~ collect
    }
    let normals@Int -> Self -> Seq<Double>: { n, self |
        let s: self$source
        { i@Int | s$nextGaussian<> } ~ (0..<n)$map ~ collect
    }

    // ---------- 列から選ぶ ----------

    // 1 つ選ぶ。空の列なら Maybe.Null
    let choice@Seq<T!> -> Self -> T!?: { xs, self |
        let all: xs ~ collect
        all$isEmpty ~ if { Maybe.Null } { ((0, all$size - 1) ~ self$int) ~ all$get }
    }
    let shuffle@Seq<T!> -> Self -> Seq<T!>: { xs, self |
        let all: xs ~ collect
        (all$size ~ self$order)$map { i | all#i } ~ collect
    }
    // 重ならないように n 個選ぶ
    let sample@Int -> Seq<T!> -> Self -> Seq<T!>: { n, xs, self |
        let all: xs ~ collect
        n < 0 || n > all$size ~ if { panic { "" + all$size + " 個の中から " + n + " 個は選べません" } }
        (n ~ (all$size ~ self$order)$take)$map { i | all#i } ~ collect
    }
    // 0 から n - 1 までを並べ替えたもの
    let order@Int -> Self -> Seq<Int>: { n, self |
        let keys: n ~ self$values
        { i@Int | keys#i } ~ (0..<n)$sortBy ~ collect
    }

    // いくつも引くときの乱数。next の並びと重ならないように、別のところから始める
    let source@Self -> java.util.SplittableRandom: { self | ($state ~ mixed) ~ java.util.SplittableRandom<Long> }
    let mixed@Long -> Long: { n | (n ~ java.util.SplittableRandom<Long>)$nextLong<> }
    let checkRange@Int -> Int -> Unit: { low, high |
        low > high ~ if { panic { "範囲が逆です: " + low + " から " + high } }
        unit
    }
}
