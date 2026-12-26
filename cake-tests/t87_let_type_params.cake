// let f<T!>@… の <T!> は型引数の宣言（書かなくても同じ）
let id <T!> @ T! -> T! : { x | x }
(3 ~ id) + 1 ~ outln
("a" ~ id) ~ outln

let second<A!, B!>@A! -> B! -> B!: { a, b | b }
((1, "x") ~ second) ~ outln

// 関数の引数の注釈でも T! を使える
let firstOr<T!>@T! -> Seq<T!> -> T!: { d@T!, xs | xs$first ? d }
((0, (5, 6) ~ seq) ~ firstOr) + 1 ~ outln

// 注釈に出てこない <Int!> は、いちばん外側の Int へのオーバーロード
let kind<Int!>: { v | "int" }
let kind<_>: { v | "other" }
(1 ~ kind) ~ outln
("a" ~ kind) ~ outln
