// trait Box: 自分の型でも、自動で包む、? で取り出す、ができる
let Loading<T!>: enum {
    Done[value@T!]
    Waiting
    @Box<T!> {
        impl let wrap: { v | v ~ Self.Done }
        impl let unwrap@Self -> T!?: match { Done[v] => v; Waiting => Maybe.Null }
    }
}
let x@Loading<Int>: 5
x ~ outln
(x ? 0, Loading.Waiting ? 0) ~ seq ~ outln
x$get + 1 ~ outln
let load2@Int -> Loading<Int>: { n | n + 1 }
(3 ~ load2) ~ outln
({ Loading.Waiting$get } ~ try) ~ match { Value[_] => "ある"; Error[_] => "ない" } ~ outln

// レコード
let Tag: [value@Int, name@String] {
    @Box<Int> {
        impl let wrap: { v | (v, "自動") ~ Self }
        impl let unwrap: { self | $value }
    }
}
let t@Tag: 3
t ~ outln
(t ? 0) * 2 ~ outln

// どの箱でも受け取る関数
let orZero@Box<Int> -> Int: { b | b ? 0 }
(5 ~ Maybe.Value ~ orZero, Maybe.Null ~ orZero, { 1 / 0 } ~ try ~ orZero, { 4 } ~ try ~ orZero, x ~ orZero, t ~ orZero) ~ seq ~ outln

// T? と Result に共通のメンバー
let v@Int?: 5
let r: { 21 } ~ try
(v$get, r$get) ~ seq ~ outln
v$unwrap ~ outln
r$unwrap ~ outln
({ 1 / 0 } ~ try)$unwrap ~ outln
{ n | n * 2 } ~ v$map ~ outln
{ n | n * 2 } ~ r$map ~ outln
{ n | n / 0 } ~ r$map ~ outln
