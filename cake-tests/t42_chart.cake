// グラフと表の画像
use `dataframe`
let df: "sales.csv" ~ IO.readCsv
let dims: { c | let img: c ~ Chart.image; (img$getWidth, img$getHeight) ~ seq }

(("city", "qty") ~ df$barChart ~ ("都市別の数量" ~ Chart.title) ~ dims) ~ outln
(("date", ("price", "qty") ~ seq) ~ df$lineChart ~ ((600, 300) ~ Chart.size) ~ dims) ~ outln
(("price", "qty") ~ df$scatterChart ~ (1 ~ Chart.scale) ~ dims) ~ outln
(("price", 4) ~ df$histogram ~ dims) ~ outln
(("city", "qty") ~ df$pieChart ~ ("dark" ~ Chart.theme) ~ dims) ~ outln
(df$tableImage ~ (1 ~ Chart.scale) ~ ("price" ~ Chart.heat) ~ dims)$size ~ outln

// Seq から
let c: (("A", "B", "C") ~ seq, (3, 5, 2) ~ seq) ~ Chart.bar ~ Chart.labels ~ Chart.horizontal
(c ~ dims) ~ outln
let dir: "java.io.tmpdir" ~ java.lang.System.getProperty
let path: c ~ ("Seq から" ~ Chart.title) ~ ((dir + "/cake_chart_test.png") ~ Chart.save)
(path ~ java.io.File<String>)$exists ~ outln
(((c ~ Chart.png) ~ java.lang.reflect.Array.getLength)$get > 1000) ~ outln
