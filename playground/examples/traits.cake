// trait は、型が持つべきメンバーを決めます。
let Named: trait {
    let name@Self -> String
    let hello: { self | "こんにちは、" + self$name + "さん" }
}

let User: [id@Int, nick@String] {
    @Named { impl let name: { self | $nick } }
}
((1, "ケーキ") ~ User)$hello ~ outln

// 演算子も trait で付けられます。
let Vec: [x@Double, y@Double] {
    @Add { impl let add: { o, self | ($x + o$x, $y + o$y) ~ Self } }
    @Neg { impl let neg: { self | (-$x, -$y) ~ Self } }
}
let v: (1.0, 2.0) ~ Vec
let w: (0.5, 0.5) ~ Vec
v + w ~ outln
-v ~ outln
