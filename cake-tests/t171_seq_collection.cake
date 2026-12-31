// Java のコレクションを 1 つだけ seq に渡すと、中身を並べる
let set: unit ~ java.util.LinkedHashSet<>
"a" ~ set$add
"b" ~ set$add
let xs: set ~ seq
"c" ~ set$add                       // 後から足しても、xs は変わらない
(xs$size, set$size) ~ seq ~ outln
({ x | x + "!" } ~ xs$map) ~ outln

let list: unit ~ java.util.ArrayList
1 ~ list$add<_>
2 ~ list$add<_>
list ~ seq ~ outln
let any@Dyn: list                   // 型が分からないときも同じ
any ~ seq ~ outln
((unit ~ java.util.HashSet<>) ~ seq)$isEmpty ~ outln

// 2 つ以上、#(…)、Cake の Seq、文字列は、そのまま要素になる
(list, 3) ~ seq ~ outln
#(list)$size ~ outln
(#(1, 2) ~ seq)$size ~ outln
("ab" ~ seq)$size ~ outln
5 ~ seq ~ outln
