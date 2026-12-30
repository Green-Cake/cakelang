// クラスの継承（Cake の型どうし）
let U: [a@Int, x@Int] {
    let sum: { self | $a + $x }
    let hello: { self | "U!" }
    let greet: { name, self | name + ": " + self$hello }
    let scaled@Int -> Self -> Int: { k, self | k * self$sum }
}
let T: [a@Int, b@String] <- U[a, a * 10] {
    impl let hello: { self | "T(" + $b + ") <- " + super$hello }
    impl let scaled: { k, self | (k + 1, super) ~ Super.scaled }
    let both: { self | self$hello + " / " + (super ~ Super.hello) + " / " + (self ~ Super.hello) }
}
let t: (3, "b") ~ T
t ~ outln
t$a ~ outln
t$x ~ outln
t$b ~ outln
t$sum ~ outln
t$hello ~ outln
("cake") ~ t$greet ~ outln
2 ~ t$scaled ~ outln
t$both ~ outln

// 親の型の場所に渡せる。メソッドは値の型のものが呼ばれる
let show@U -> String: { u | u$hello + " " + u$sum }
t ~ show ~ outln
(1, 2) ~ U ~ show ~ outln
let hs: (t, (1, 2) ~ U) ~ seq
hs ~ for { u | u$hello ~ outln }
t ~ U.hello ~ outln
(t, U) ~ is ~ outln
(t, T) ~ is ~ outln
((1, 2) ~ U, T) ~ is ~ outln

// 継承したフィールドも、コピーと比較の対象になる
(t ~ [x: 7]) ~ outln
(t ~ [a: 1]) ~ outln
((t ~ [x: 7]) = t) ~ outln
(((3, "b") ~ T) = t) ~ outln
let up@U: t
(up ~ [a: 5]) ~ outln
(up ~ U[a: 6])$hello ~ outln

// 分解は、コンストラクタの引数と同じ並び
let (p, q): t
p ~ outln
q ~ outln

// 3段の継承と、フィールドのない型
let V: [] <- T[1, "v"] {
    impl let hello: { self | "V <- " + super$hello }
}
let v: unit ~ V
v ~ outln
v$hello ~ outln
v$sum ~ outln
v ~ show ~ outln

// 本体のない型
let W: [n@Double] <- U[1, 2]
(1.5 ~ W) ~ outln
(1.5 ~ W)$hello ~ outln

// 型引数
let Box<T!>: trait { let get@Self -> T! }
let Cell: [value@A!] {
    let show: { self | "Cell " + $value }
    @Box<A!> { impl let get: { self | $value } }
}
let IntCell: [n@Int] <- Cell<Int>[n + 1] {
    let twice: { self | $value * 2 }
}
let Named: [value@B!, name@String] <- Cell[value] {
    impl let show: { self | $name + "=" + super$show }
    impl let get: { self | $value }
}
let c: 4 ~ IntCell
c ~ outln
c$twice ~ outln
(c$get + 1) ~ outln
let useBox@Box<Int> -> Int: { b | b$get * 100 }
c ~ useBox ~ outln
((5, "five") ~ Named) ~ useBox ~ outln
((5, "five") ~ Named)$show ~ outln

// 親が実装した trait のメンバーの上書き
let Shape: trait {
    let area@Self -> Double
    let info: { self | "area " + self$area }
}
let Rect: [w@Double, h@Double] {
    @Shape { impl let area: { self | $w * $h } }
}
let Square: [w@Double] <- Rect[w, w]
let Half: [w@Double] <- Rect[w, w] {
    impl let area: { self | super$area / 2 }
    impl let info: { self | "half " + super$info }
}
let info@Shape -> String: { s | s$info }
(2.0, 3.0) ~ Rect ~ info ~ outln
2.0 ~ Square ~ info ~ outln
2.0 ~ Half ~ info ~ outln
((2.0 ~ Half), Shape) ~ is ~ outln

// 親のメンバーで trait を実装する
let Hello: trait { let hello@Self -> String; let twice: { self | self$hello + self$hello } }
let H: [] <- U[1, 1] { @Hello { } }
(unit ~ H)$twice ~ outln

// オーバーロードは、いちばん近い型の候補
let kind<U>: { _ | "U" }
let kind<T>: { _ | "T" }
t ~ kind ~ outln
v ~ kind ~ outln
(1.5 ~ W) ~ kind ~ outln

// Maybe の戻り値
let F: [n@Int] {
    let find@Int -> Self -> Int?: { k, self | (k = $n) ~ if { k } }
}
let G: [n@Int] <- F[n] {
    impl let find: { k, self | k + 100 }
}
let f@F: 1 ~ G
(5 ~ f$find ? 0) ~ outln
(5 ~ (1 ~ F)$find ? 0) ~ outln
