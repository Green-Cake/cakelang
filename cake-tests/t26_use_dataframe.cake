use `dataframe`
let df: (("name", "score") ~ seq, (("a", 3) ~ seq, ("b", 5) ~ seq) ~ seq) ~ DataFrame.fromRows
("score" ~ df$sortByDesc)$show
("score" ~ df$sum) ~ outln
