// 同じくらい合う候補が 2 つあって決められない
let Animal: [name@String]
let Dog: [name@String, age@Int] <- Animal[name]
let h<Animal, Dog>: { x, y | "Animal,Dog" }
let h<Dog, Animal>: { x, y | "Dog,Animal" }
let d: ("p", 3) ~ Dog
(d, d) ~ h ~ outln
