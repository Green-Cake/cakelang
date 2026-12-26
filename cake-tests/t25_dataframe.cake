let df: "sales.csv" ~ IO.readCsv
df$show
df$shape ~ outln
("city" ~ df$col) ~ outln
(("price", 4) ~ df$getBy) ~ outln
(("city", { c | c = "Tokyo" }) ~ df$whereColumn)$rowCount ~ outln
(("city", "price") ~ seq ~ df$select)$show
("price" ~ df$sortByDesc)$show
("city" ~ df$countBy)$show
(("city", "qty", Seq.sum) ~ df$groupBy)$show
("price" ~ df$describe)$show
(("total", { cell | ("price" ~ cell) * ("qty" ~ cell) }) ~ df$withColumn)$show
("item" ~ df$dropColumns)$show
(("qty", "count") ~ df$rename)$columns ~ outln
(2 ~ df$head)$show
(2 ~ df$tail)$show
(("price" ~ df$mean) ? 0.0) ~ outln
("city" ~ df$unique) ~ outln
let xs: #(5, 3, 8, 1) ~ collect
xs$sort ~ outln
(", " ~ xs$join) ~ outln
({ x | x > 2 } ~ xs$count) ~ outln
((0, { a, b | a + b }) ~ xs$fold) ~ outln
({ x | x % 2 } ~ xs$groupBy) ~ outln
((1, 99) ~ xs$set) ~ outln
(({ x | (x < 5) ~ if { x + 1 } { unit } }, 0) ~ Seq.produceWithCurrent) ~ outln
