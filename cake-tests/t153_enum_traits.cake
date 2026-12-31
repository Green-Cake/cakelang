// enum の本体に、演算子の trait、型引数、Java の interface を書く
let Expr: enum {
    Num[v@Int]
    Plus[l@Expr, r@Expr]
    Times[l@Expr, r@Expr]
    let eval@Self -> Int: { self | self ~ match {
        Num[v] => v
        Plus[l, r] => l$eval + r$eval
        Times[l, r] => l$eval * r$eval
    } }
    @Add { impl let add: { o, self | (self, o) ~ Self.Plus } }
    @Mul { impl let mul: { o, self | (self, o) ~ Self.Times } }
    @Neg { impl let neg: { self | (-1 ~ Self.Num, self) ~ Self.Times } }
    // 違うバリアントどうしも、この eq で比べる
    @Eq { impl let eq: { o, self | self$eval = o$eval } }
    @Hash { impl let hash: { self | self$eval } }
    @Show { impl let show: { self | self ~ match {
        Num[v] => "" + v
        Plus[l, r] => "(" + l + " + " + r + ")"
        Times[l, r] => l + " * " + r
    } } }
}
let two@Expr: 2 ~ Expr.Num
let three: 3 ~ Expr.Num
let e: two * three + -two
e ~ outln
e$eval ~ outln
(e = (4 ~ Expr.Num), e != two, two = three) ~ seq ~ outln
(#(e, 4 ~ Expr.Num, two)$distinct$size) ~ outln

// @AutoHash はバリアントとフィールドから計算する
let Key: enum {
    Id[n@Int]
    Name[s@String]
    @Eq { impl let eq: { o, self | (self ~ Self.text) = (o ~ Self.text) } }
    @AutoHash
    let text: { self | self ~ match { Id[n] => "#" + n; Name[s] => s } }
}
(#(1 ~ Key.Id, 1 ~ Key.Id, "a" ~ Key.Name)$distinct) ~ outln

// 型引数
let Tree<T!>: enum {
    Leaf { impl let size: { self | 0 }; impl let toList: { self | seq } }
    Node[left@Tree<T!>, value@T!, right@Tree<T!>] {
        impl let size: { self | $left$size + 1 + $right$size }
        impl let toList: { self | $right$toList ~ ($left$toList + $value)$concat }
    }
    let size@Self -> Int
    let toList@Self -> Seq<T!>
    let single@T! -> Self: { x | (Self.Leaf, x, Self.Leaf) ~ Self.Node }
    let isEmpty: { self | self$size = 0 }
}
let t: (Tree.Leaf, 5, 7 ~ Tree.single) ~ Tree.Node
t$size ~ outln
t$toList ~ outln
(t$isEmpty, Tree.Leaf$isEmpty) ~ seq ~ outln

// 型引数のある trait と、書かなかったメンバー（バリアントが実装する）
let Box<T!>: trait { let get@Self -> T!; let limit@Int?; let twice@Self -> Seq<T!>: { self | #(self$get, self$get) } }
let Cell: enum {
    One[n@Int] { impl let get: { self | $n }; impl let limit: 3 }
    Zero { impl let get: { self | 0 } }
    @Box<Int> { impl let limit: Maybe.Null }
}
let c@Cell: 4 ~ Cell.One
(c$limit, Cell.Zero$limit) ~ seq ~ outln
let sum2@Box<Int> -> Int: { b | (b$twice#0 + b$twice#1) + (b$limit ? 0) }
(c ~ sum2, Cell.Zero ~ sum2) ~ seq ~ outln

// Java の interface と、Seq
let Rank: enum {
    Lo[n@Int]; Hi[n@Int]
    let rank@Self -> Int: { self | self ~ match { Lo[n] => n; Hi[n] => n + 100 } }
    @java.lang.Comparable<Rank> { impl let compareTo: { o, self | self$rank - o$rank } }
}
let set: unit ~ java.util.TreeSet
#(1 ~ Rank.Hi, 5 ~ Rank.Lo, 2 ~ Rank.Lo) ~ for { x | x ~ set$add; unit }
set ~ outln
let Count: enum {
    Up[n@Int]; Down[n@Int]
    @Seq<Int> { impl let iterator: { self | (self ~ match { Up[n] => 0..n ~ collect; Down[n] => (0..n ~ collect)$reverse })$iterator } }
}
((3 ~ Count.Down)$map { x | x * 2 }) ~ outln
