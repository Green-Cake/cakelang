// 関数型 interface: 値を作る、合成、途中までの適用、例外、実行時に決まる引数
use java.util.function.*
use java.util.Comparator
let P: [name@String, age@Int]
let xs: unit ~ java.util.ArrayList
#(("b", 3) ~ P, ("a", 5) ~ P) ~ for { p | p ~ xs$add }
let first@Int -> String: { n |
    ({ x | x$age = n } ~ xs$stream$filter)$findFirst$isPresent ~ if { "ある" } { "なし" }
}
(5 ~ first, 9 ~ first) ~ seq ~ outln
let s: { unit } ~ Supplier
(s$get = unit) ~ outln
{ ({ 1 / 0 } ~ Supplier)$get } ~ try ~ match { Value[v] => "ok"; Error[e] => e$getMessage } ~ outln
let cmp@Int -> Comparator: { sign | { a@Int, b@Int | sign * (a - b) } ~ Comparator }
let zs: unit ~ java.util.ArrayList
#(3, 1, 2) ~ for { x | x ~ zs$add }
(-1 ~ cmp) ~ zs$sort
zs ~ outln
(-1 ~ cmp)$reversed ~ zs$sort
zs ~ outln
("q" ~ ({ x | 3 } ~ ToDoubleFunction)$applyAsDouble) ~ outln
let inc: { x@Int | x + 1 }
let twice: { x@Int | x * 2 }
(5 ~ ((inc & twice) ~ UnaryOperator)$apply) ~ outln
let sub: { a@Int, b@Int | a - b }
(5 ~ (((10, _) ~ sub) ~ UnaryOperator)$apply) ~ outln
let run2: { f, r | f ~ r$forEach }
({ x | x$name ~ outln }, xs) ~ run2
{ a | { b | a$age - b$age } } ~ xs$sort
xs$size ~ outln
let later: ({ t@Int | t + 1 } ~ (({ 41 } ~ java.util.concurrent.CompletableFuture.supplyAsync)$thenApply))$join
later ~ outln
