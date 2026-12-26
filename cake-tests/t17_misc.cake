let p: (1 & 2)
p ~ outln
let comp: { x | x + 1 } & { x | x * 2 }
3 ~ comp ~ outln
let w2: (" ", "x y") ~ split
w2 ~ outln
var t: "s"
t: t + 1
t ~ outln
let opt: { x | x ~ tryInt ? -1 }
"5" ~ opt ~ outln
"z" ~ opt ~ outln
let nested: { a | { b | { c | a + b + c } } }
(1, 2, 3) ~ nested ~ outln
let dc: #("k", 1, "j", 2) ~ dict
(dc#"k") ~ outln
