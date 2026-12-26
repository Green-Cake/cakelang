// 組み込みの Maybe と ?
let v1: 10 ~ Maybe.Value
let v2: Maybe.Null

(v1 ? 0) ~ outln
(v2 ? 0) ~ outln

// Value なら右辺は計算しない
let noisy: { "evaluated!" ~ outln; -1 }
(v1 ? (unit ~ noisy)) ~ outln
(v2 ? (unit ~ noisy)) ~ outln

// 型: Maybe<Int> ? Int は Int
let parse@String -> Maybe<Int>: { s |
    (s = "") ~ if { Maybe.Null } { (s ~ java.lang.Integer.parseInt) ~ Maybe.Value }
}
let n@Int: ("42" ~ parse) ? 0
(n + 1) ~ outln
let m@Int: ("" ~ parse) ? 7
m ~ outln

// つなげる
let firstOk: ("" ~ parse) ? ("" ~ parse) ? ("5" ~ parse) ? 0
firstOk ~ outln

// 読めなければ Maybe.Null なので右辺へ
(false ~ if { 1 } ? 2) ~ outln
// Maybe でない値はそのまま
(3 ? 4) ~ outln

// match と組み合わせる
let showM@Maybe<Int> -> String: match {
    Value[x] => "got " + x
    Null => "none"
}
("8" ~ parse ~ showM) ~ outln
("" ~ parse ~ showM) ~ outln

// 型の分からない値
let dynq: { x | x ? "default" }
(v1 ~ dynq) ~ outln
(v2 ~ dynq) ~ outln
("plain" ~ dynq) ~ outln
