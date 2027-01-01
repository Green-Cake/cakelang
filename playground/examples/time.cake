// 日付どうしの引き算や、期間の足し算ができます。
use `time`

let start: (2027, 1, 31) ~ Date
start + (3 ~ Period.days) ~ outln
start + (1 ~ Period.months) ~ outln      // ない日は、その月の最後の日

let christmas: (2027, 12, 25) ~ Date
("クリスマスまで " + (christmas - start)$dayCount + " 日（" + christmas$weekday + "）") ~ outln

// 時刻には、時計で計る長さも足せます。
let meeting: (9, 30) ~ start$at
"M月d日 H:mm" ~ (meeting + (90 ~ Duration.minutes))$format ~ outln

// @Add<右辺, 結果> と書くと、自分の型でも違う型どうしの + を決められます。
let Money: [yen@Int] {
    @Add<Int, Self> { impl let add: { n, self | ($yen + n) ~ Self } }
    @Div<Self, Double> { impl let div: { o, self | $yen * 1.0 / o$yen } }
}
let price: (300 ~ Money) + 20
price ~ outln
price / (100 ~ Money) ~ outln
