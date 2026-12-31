// 静的な型では分からないときは、実行時にエラーになる
let Animal: [name@String]
let Dog: [name@String, age@Int] <- Animal[name]
let h<Animal, Dog>: { x, y | "Animal,Dog" }
let h<Dog, Animal>: { x, y | "Dog,Animal" }
let a@Animal: ("p", 3) ~ Dog
"ここまでは動く" ~ outln
(a, a) ~ h ~ outln
