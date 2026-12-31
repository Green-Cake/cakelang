// #(キー: 値) で、変えられない表（Dict）を作ります。
let prices: #("tea": 300, "cake": 500)
prices#"cake" ~ outln

// $get は T? を返します。なければ ? の後の値になります。
("milk" ~ prices$get) ? 0 ~ outln

// 足したり変えたりすると、新しい Dict ができます。もとの表は変わりません。
let more: ("milk", 200) ~ prices$put
more ~ outln
prices ~ outln

// 列を、値の種類ごとにまとめます。
let words: #("tea", "cake", "pie", "jam")
words$groupBy { w | w$length } ~ outln
words$countBy { w | w$length } ~ outln

// 重なりのない集まりは Set。+ で合わせ、- で除きます。
let a: #(1, 2, 3, 2) ~ Set.of
let b: #(3, 4) ~ Set.of
a + b ~ outln
a - b ~ outln
