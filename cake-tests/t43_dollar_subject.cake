// $x の左辺の省略: まず self、self に x がなければ it。名前を書いた引数は関係しない
let P: [name@String, tags@Seq] {
    // { t | … } の中の $name は self$name
    let greet: { self | $tags$map { t | t + "@" + $name } }
    // { … }（暗黙の it）の中: self に length はないので it$length
    let lens: { self | $tags$map { $length } }
    // self にも it にもある名前は self
    let names: { self | $tags$map { $name } }
}
let p: ("cake", ("a", "bb", "ccc") ~ seq) ~ P
p$greet ~ outln
p$lens ~ outln
p$names ~ outln

// self だけ・it だけ
let up: { "abc"$toUpperCase }
let f: { $length }
("hello" ~ f) ~ outln
let g: { x | { $length } }
("four" ~ ("ignored" ~ g)) ~ outln

// 型の分からない self（Dyn）でも実行時に選ぶ
let h: { self | (1, 2, 3) ~ seq ~ map! { $size } }
let q: { self | ("x", "yy") ~ seq ~ map! { $length } }
