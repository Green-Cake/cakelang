// 単回帰と重回帰（stats.cake）
use `dataframe`

// NIST が正解値を公表している Longley のデータ（説明変数どうしの相関が強く、計算の誤差が出やすい）
let longley: #(
    "y,deflator,gnp,unemployed,armed,population,year",
    "60323,83.0,234289,2356,1590,107608,1947", "61122,88.5,259426,2325,1456,108632,1948",
    "60171,88.2,258054,3682,1616,109773,1949", "61187,89.5,284599,3351,1650,110929,1950",
    "63221,96.2,328975,2099,3099,112075,1951", "63639,98.1,346999,1932,3594,113270,1952",
    "64989,99.0,365385,1870,3547,115094,1953", "63761,100.0,363112,3578,3350,116219,1954",
    "66019,101.2,397469,2904,3048,117388,1955", "67857,104.6,419180,2822,2857,118734,1956",
    "68169,108.4,442769,2936,2798,120445,1957", "66513,110.8,444546,4681,2637,121950,1958",
    "68655,112.6,482704,3813,2552,123366,1959", "69564,114.2,502601,3931,2514,125368,1960",
    "69331,115.7,518173,4806,2572,127852,1961", "70551,116.9,554894,4007,2827,130081,1962"
) ~ IO.readCsv
let near@Double -> Double -> Bool: { a, b | ((a - b) ~ Stats.M.abs) <= 0.000000001 * (b ~ Stats.M.abs) }
let allNear@Seq<Double> -> Seq<Double> -> Bool: { xs, ys | { i | (xs#i, ys#i) ~ near } ~ (0..<ys$size)$all }

let m: (("deflator", "gnp", "unemployed", "armed", "population", "year") ~ seq, "y") ~ longley$regress
m$show
(m$coefficients, #(-3482258.63459582, 15.0618722713733, -0.0358191792925910, -2.02022980381683, -1.03322686717359, -0.0511041056535807, 1829.15146461355)) ~ allNear ~ outln
(m$standardErrors, #(890420.383607373, 84.9149257747669, 0.0334910077722432, 0.488399681651699, 0.214274163161675, 0.226073200069370, 455.478499142212)) ~ allNear ~ outln
((m$sigma, m$r2, m$f) ~ seq, #(304.854073561965, 0.995479004577296, 330.285339234588)) ~ allNear ~ outln
(m$df, m$n) ~ seq ~ outln

// 単回帰
let xs: #(1, 2, 3, 4, 5)
let s: (xs, #(2.1, 3.9, 6.2, 7.8, 10.1)) ~ Stats.regress
s$summary ~ outln
((s$intercept, s$slope) ~ seq, #(0.05, 1.99)) ~ allNear ~ outln
((6 ~ s$predict), 11.99) ~ near ~ outln
({ v | v ~ Stats.number } ~ ((6, 0.95) ~ s$predictRange)$map) ~ outln
((0.95 ~ s$confidence)$map { r | r$map { v | v ~ Stats.number } }) ~ outln
s$fitted$size ~ outln
// 説明変数が 1 つなら F = t²
(s$f, (s$tValues#1) * (s$tValues#1)) ~ near ~ outln

// 数でない値のある行は除く
let gaps: #("x,z,y", "1,2,3.1", "2,,4", "3,1,5.2", "4,5,9", "5,3,8.1", "6,6,12.3", "7,2,n/a") ~ IO.readCsv
let g: (("x", "z") ~ seq, "y") ~ gaps$regress
(g$dropped, g$n, g$names) ~ seq ~ outln
(("z" ~ g$coef) = (g$coefficients#2)) ~ outln
((((5, 3) ~ seq) ~ g$predict), g$fitted#3) ~ near ~ outln

// 基本の統計量と分布
(((2, 4, 4, 4, 5, 5, 7, 9) ~ seq ~ Stats.variance), 32.0 / 7.0) ~ near ~ outln
((("x", "y") ~ (#("x,y", "1,2", "2,4", "3,7") ~ IO.readCsv)$correlation), 0.9933992677987828) ~ near ~ outln
((((0.95, 10.0) ~ Stats.tQuantile), 10.0) ~ Stats.tTest, 0.05) ~ near ~ outln
((0.0, 5.0) ~ Stats.tTest) ~ outln

// グラフ
let dims: { c | let img: c ~ Chart.image; (img$getWidth, img$getHeight) ~ seq }
(s$chart ~ dims, m$chart ~ dims, m$residualChart ~ dims) ~ seq ~ outln
s$chart$data$lines$size ~ outln
