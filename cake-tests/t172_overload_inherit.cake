// 継承とオーバーロード: 変数の注釈ではなく、値の実際の型で、いちばん具体的な候補を選ぶ
let Animal: [name@String]
let Dog: [name@String, age@Int] <- Animal[name]
let Puppy: [name@String] <- Dog[name, 0]
let Cat: [name@String] <- Animal[name]
let f<Animal>: { x | "Animal" }
let f<Dog>: { x | "Dog" }
let d: ("p", 3) ~ Dog
let c: "c" ~ Cat
let a@Animal: d
(a ~ f, c ~ f, ("r" ~ Puppy) ~ f, ("q" ~ Animal) ~ f) ~ seq ~ outln

// <Dog, Dog> があるので、2 つとも Dog でも 1 つに決まる
let meet<Animal, Dog>: { x, y | "Animal,Dog" }
let meet<Dog, Animal>: { x, y | "Dog,Animal" }
let meet<Dog, Dog>: { x, y | "Dog,Dog" }
((c, d) ~ meet, (d, c) ~ meet, (a, a) ~ meet) ~ seq ~ outln

// 決まらない候補があっても、1 つに決まる呼び出しは使える
let pair<Animal, Dog>: { x, y | "Animal,Dog" }
let pair<Dog, Animal>: { x, y | "Dog,Animal" }
((c, d) ~ pair, (d, c) ~ pair) ~ seq ~ outln

// 部分適用の _ は、値がそろってから選ぶ
let k<Int, Int>: { x, y | "Int,Int" }
let k<String, Int>: { x, y | "String,Int" }
let p: (_, 1) ~ k
("s" ~ p, 2 ~ p) ~ seq ~ outln
