// 数学の関数と定数
//
//   (-3 ~ Math.abs) ~ outln                 3
//   (15, 0, 10) ~ Math.clamp ~ outln        10（0 以上 10 以下に収める）
//   (3.14159, 2) ~ Math.roundTo ~ outln     3.14
//
// 角度はラジアン。度から直すには 90.0 ~ Math.radians と書く。

namespace Math {

    let J: java.lang.Math

    let pi: 3.141592653589793
    let tau: 6.283185307179586      // 2π
    let e: 2.718281828459045

    // ---------- 大きさ ----------

    let abs<Int>: { x@Int | x < 0 ~ if { -x } { x } }
    let abs<Long>: { x@Long | x < 0L ~ if { -x } { x } }
    let abs<Double>: { x@Double | x ~ J.abs<Double> }

    // 正なら 1、負なら -1、0 なら 0
    let sign<Int>: { x@Int | x > 0 ~ if { 1 } { x < 0 ~ if { -1 } { 0 } } }
    let sign<Long>: { x@Long | x > 0L ~ if { 1 } { x < 0L ~ if { -1 } { 0 } } }
    let sign<Double>: { x@Double | x > 0.0 ~ if { 1 } { x < 0.0 ~ if { -1 } { 0 } } }

    // 2 つのうち小さいほうと大きいほう。列の中から選ぶには xs$min、xs$max を使う
    let min<Int, Int>: { a@Int, b@Int | a < b ~ if { a } { b } }
    let min<Long, Long>: { a@Long, b@Long | a < b ~ if { a } { b } }
    let min<Double, Double>: { a@Double, b@Double | (a, b) ~ J.min<Double, Double> }
    let max<Int, Int>: { a@Int, b@Int | a > b ~ if { a } { b } }
    let max<Long, Long>: { a@Long, b@Long | a > b ~ if { a } { b } }
    let max<Double, Double>: { a@Double, b@Double | (a, b) ~ J.max<Double, Double> }

    // low 以上 high 以下に収める
    let clamp<Int, Int, Int>: { x@Int, low@Int, high@Int | x < low ~ if { low } { x > high ~ if { high } { x } } }
    let clamp<Long, Long, Long>: { x@Long, low@Long, high@Long | x < low ~ if { low } { x > high ~ if { high } { x } } }
    let clamp<Double, Double, Double>: { x@Double, low@Double, high@Double | x < low ~ if { low } { x > high ~ if { high } { x } } }

    // ---------- 丸め ----------

    let floor@Double -> Double: { x | x ~ J.floor }
    let ceil@Double -> Double: { x | x ~ J.ceil }
    // 四捨五入。負の数は 0 から遠いほうへ（-2.5 は -3.0）
    let round@Double -> Double: { x | (x, 0) ~ roundTo }
    // 小数点の下 digits 桁に四捨五入
    let roundTo@Double -> Int -> Double: { x, digits |
        x ~ isFinite ~ if {
            ((digits, java.math.RoundingMode.HALF_UP) ~ (x ~ java.math.BigDecimal.valueOf<Double>)$setScale<Int, java.math.RoundingMode>)$doubleValue
        } { x }
    }
    // 有効数字 digits 桁に四捨五入
    let significant@Double -> Int -> Double: { x, digits |
        x ~ isFinite ~ if { ((digits ~ java.math.MathContext<Int>) ~ (x ~ java.math.BigDecimal.valueOf<Double>)$round)$doubleValue } { x }
    }

    // ---------- べき乗、対数、三角関数 ----------

    let sqrt@Double -> Double: { x | x ~ J.sqrt }
    let cbrt@Double -> Double: { x | x ~ J.cbrt }
    let pow@Double -> Double -> Double: { x, n | (x, n) ~ J.pow }
    let exp@Double -> Double: { x | x ~ J.exp }
    let ln@Double -> Double: { x | x ~ J.log }
    let log10@Double -> Double: { x | x ~ J.log10 }
    let log@Double -> Double -> Double: { x, base | (x ~ J.log) / (base ~ J.log) }
    let hypot@Double -> Double -> Double: { x, y | (x, y) ~ J.hypot }

    let sin@Double -> Double: { x | x ~ J.sin }
    let cos@Double -> Double: { x | x ~ J.cos }
    let tan@Double -> Double: { x | x ~ J.tan }
    let asin@Double -> Double: { x | x ~ J.asin }
    let acos@Double -> Double: { x | x ~ J.acos }
    let atan@Double -> Double: { x | x ~ J.atan }
    let atan2@Double -> Double -> Double: { y, x | (y, x) ~ J.atan2 }
    let radians@Double -> Double: { degrees | degrees ~ J.toRadians }
    let degrees@Double -> Double: { radians | radians ~ J.toDegrees }

    // ---------- 比べる、つなぐ ----------

    let isFinite@Double -> Bool: { x | x - x = 0.0 }      // 無限大と NaN では x - x が NaN になる
    // 計算の誤差を除けば等しいか
    let near@Double -> Double -> Bool: { a, b |
        (a = b) || (a ~ isFinite) && (b ~ isFinite) && (((a - b) ~ abs) <= 0.000000001 * ((1.0, (a ~ abs, b ~ abs) ~ max) ~ max))
    }
    // t が 0 なら a、1 なら b、その間はまっすぐつなぐ
    let lerp@Double -> Double -> Double -> Double: { a, b, t | a + (b - a) * t }

    // ---------- 整数 ----------

    // 割った余り。% と違い、a が負でも 0 以上 n 未満になる（n > 0 のとき）
    let mod@Int -> Int -> Int: { a, n | (a, n) ~ J.floorMod<Int, Int> }
    let gcd@Int -> Int -> Int: { a, b | b = 0 ~ if { a ~ abs } { (b, a % b) ~ gcd } }
    let lcm@Int -> Int -> Int: { a, b | a = 0 || b = 0 ~ if { 0 } { (a / ((a, b) ~ gcd) * b) ~ abs } }
    let isPrime@Int -> Bool: { n |
        n < 4 ~ if { n > 1 } {
            var d: 2
            loop { n % d != 0 && ((d ~ toLong) * (d ~ toLong) <= (n ~ toLong)) ~ if { d: d + 1; true } { false } }
            n % d != 0
        }
    }
    let factorial@Int -> Long: { n |
        n < 0 || n > 20 ~ if { panic { "factorial は 0 から 20 までです: " + n } }
        var r: 1L
        1..n ~ for { i | r: r * (i ~ toLong) }
        r
    }
    // n 個から k 個を選ぶ組み合わせの数
    let choose@Int -> Int -> Long: { n, k |
        k < 0 || k > n ~ if { 0L } {
            var r: 1L
            let m: (k, n - k) ~ min
            1..m ~ for { i | r: ((r, (n - m + i) ~ toLong) ~ J.multiplyExact<Long, Long>) / (i ~ toLong) }
            r
        }
    }
}
