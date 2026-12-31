// (v, T) ~ is が true の側では、v を T の値として使える（let と引数）
use java.awt.Component
use javax.swing.JLabel
let S: trait { let go@Self -> Int }
let A: [n@Int, name@String] {
    let hello: { self | "hello " + $name }
    @S { impl let go@Self -> Int: { self | $n } }
}
let B: [m@Double] { @S { impl let go@Self -> Int: { self | 0 } } }
let useA@A -> Int: { a | a$n * 10 }

let f: { s@S |
    (s, A) ~ is ~ if {
        let g: { k@Int | s$n + k }       // 中の関数からも使える
        s$hello + " " + (s ~ useA) + " " + (1 ~ g) + " " + s$go
    } { "ほか " + s$go }
}
((1, "a") ~ A) ~ f ~ outln
(2.0 ~ B) ~ f ~ outln

// && の右と、else のない if
let big: { s@S | ((s, A) ~ is) && s$n > 5 ~ if { s$name } ? "-" }
(((9, "nine") ~ A) ~ big, ((1, "one") ~ A) ~ big, (1.0 ~ B) ~ big) ~ seq ~ outln
let both: { a@S, b@S | ((a, A) ~ is) && ((b, B) ~ is) ~ if { a$n + b$m } { -1.0 } }
(((1, "x") ~ A, 0.5 ~ B) ~ both, (0.5 ~ B, 0.5 ~ B) ~ both) ~ seq ~ outln

// 継承した型、enum のバリアント、Java のクラス、型引数
let Base: [x@Int]
let Sub: [x@Int, y@Int] <- Base[x]
let sum: { b@Base | (b, Sub) ~ is ~ if { b$x + b$y } { b$x } }
((1, 2) ~ Sub ~ sum, 1 ~ Base ~ sum) ~ seq ~ outln

let Shape: enum { Circle[r@Double]; Dot }
let radius: { s@Shape | (s, Shape.Circle) ~ is ~ if { s$r } { 0.0 } }
(1.5 ~ Shape.Circle ~ radius, Shape.Dot ~ radius) ~ seq ~ outln

let text: { c@Component | (c, JLabel) ~ is ~ if { c$getText } { "?" } }
("ラベル" ~ JLabel ~ text, unit ~ javax.swing.JPanel ~ text) ~ seq ~ outln

let Box<T!>: trait { let get@Self -> T! }
let Cell: [value@V!] { @Box<V!> { impl let get: { self | $value } } }
let inc: { b@Box<Int> | (b, Cell) ~ is ~ if { b$value + 1 } { 0 } }
(41 ~ Cell) ~ inc ~ outln

// 絞り込んだあとも、元の型の値として使える
let keep@S -> S: { s | (s, A) ~ is ~ if { s } { ((0, "new") ~ A) } }
(3.0 ~ B ~ keep, (7, "z") ~ A ~ keep) ~ seq ~ outln
let v@Int?: 5
(v, Maybe.Value) ~ is ~ if { v$value ~ outln }
