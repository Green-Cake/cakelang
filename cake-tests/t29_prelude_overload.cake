({ { 42 } } ~ do) ~ outln
(7 ~ do) ~ outln
(unit ~ ifUnit { "default" }) ~ outln
(5 ~ ifUnit { "default" }) ~ outln
("a" ~ Seq.caseSingle) ~ outln
((#("a", "b") ~ collect) ~ Seq.caseSingle) ~ outln
let df: "sales.csv" ~ IO.readCsv
df$rowCount ~ outln
let df2: ("sales.csv" ~ IO.readLines) ~ IO.readCsv
(("city", "price") ~ seq ~ df2$select)$show
("city" ~ df$select)$columns ~ outln
// オーバーロードを値として使う
let d: do
(3 ~ d) ~ outln
