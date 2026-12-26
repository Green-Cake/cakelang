// let Box<T!>: trait … trait の型引数
let Box<T!>: trait {
    let get@Self -> T!
    let put@T! -> Self -> Self
    let getOr@T! -> Self -> T!: { d, self | self$get }
    let twice: { self | (self$get, self$get) ~ seq }
}
let IntBox: [n@Int] {
    @Box<Int> {
        impl let get: { self | $n }
        impl let put: { v, self | v ~ IntBox }
    }
}
let i: 3 ~ IntBox
i$get + 1 ~ outln
(10 ~ i$put)$get + 1 ~ outln
(0 ~ i$getOr) + 1 ~ outln
i$twice ~ outln

// レコードの型引数を渡す
let Cell: [value@A!] {
    @Box<A!> {
        impl let get: { self | $value }
        impl let put: { v, self | v ~ Cell }
    }
}
("a" ~ Cell)$get + "b" ~ outln
(5 ~ Cell)$get + 1 ~ outln

// 型として使う。型引数を省くと Dyn
let plusOne@Box<Int> -> Int: { b | b$get + 1 }
(i ~ plusOne, (7 ~ Cell) ~ plusOne) ~ seq ~ outln
let unwrap<T!>@Box<T!> -> T!: { b | b$get }
(i ~ unwrap) + 1 ~ outln
(("x" ~ Cell) ~ unwrap) + "y" ~ outln
let show@Box -> Unit: { b | b$get ~ outln }
i ~ show
("s" ~ Cell) ~ show
((i, Box) ~ is, (1, Box) ~ is) ~ seq ~ outln

// フィールドで実装する、型引数が2つ
let Pair<A!, B!>: trait {
    let a@A!
    let b@Self -> B!
    let text: { self | "<" + self$a + "," + self$b + ">" }
}
let P: [impl<Pair<Int, String>> a@Int, impl<Pair<Int, String>> b@String]
let p: (1, "one") ~ P
p$text ~ outln
let sumA@Pair<Int, String> -> Int: { q | q$a + 1 }
(p ~ sumA) ~ outln
let Q: [n@Int] {
    @Pair<Int, Seq<Int>> {
        impl let a: 7
        impl let b: { self | ($n, $n) ~ seq }
    }
}
(1 ~ Q)$text ~ outln
(1 ~ Q)$a + 1 ~ outln

// 型引数が Int? なら、値を Maybe に包む
let M: [n@Int] {
    @Box<Int?> {
        impl let get: { self | $n }
        impl let put: { v, self | (v ? 0) ~ M }
    }
}
(4 ~ M)$get ~ outln
((4 ~ M)$get ? 0) + 1 ~ outln
((9 ~ (4 ~ M)$put)$get, (Maybe.Null ~ (4 ~ M)$put)$get) ~ seq ~ outln
let N: [k@Int] { @Pair<Int?, Int> { impl let a: 7; impl let b: { self | $k } } }
(1 ~ N)$a ~ outln

// trait 自身の型、enum のバリアント、型引数を省いた実装
let Node<T!>: trait {
    let item@Self -> T!
    let merge@Node<T!> -> Self -> T!
}
let Tree<T!>: enum {
    Leaf[v@T!] {
        @Node<T!> {
            impl let item: { self | $v }
            impl let merge: { other, self | other$item }
        }
    }
}
let leaf: 1 ~ Tree.Leaf
leaf$item + 1 ~ outln
((2 ~ Tree.Leaf) ~ leaf$merge) + 1 ~ outln
let Any1: [x@Int] { @Box { impl let get: { self | $x }; impl let put: { v, self | self } } }
(8 ~ Any1)$get ~ outln

// あとから足した関数でも T! を使える
namespace Box { let orElse@T! -> Self -> T!: { d, self | self$get } }
(i ~ (0 ~ Box.orElse)) + 1 ~ outln
