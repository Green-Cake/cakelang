// match: namespace、型引数、trait、クロージャ、末尾再帰、JSON
use `json`
namespace N {
    let Pt: [x@Int, y@Int]
    let S: enum { A[p@Pt]; B }
    let f@S -> Int: match { A[Pt[x, 0]] => x; A[Pt[y: y]] => y * 10; B => 0 }
}
((1, 0) ~ N.Pt ~ N.S.A ~ N.f, (1, 2) ~ N.Pt ~ N.S.A ~ N.f, N.S.B ~ N.f) ~ seq ~ outln
(3, 4) ~ N.Pt ~ match { N.Pt[a, b] | a > b => a; N.Pt[a, b] => b } ~ outln
// 型引数
let Pair: [l@A!, r@B!]
let swap@Pair<A!, B!> -> Pair<B!, A!>: match { Pair[a, b] => (b, a) ~ Pair }
(1, "x") ~ Pair ~ swap ~ outln
let firsts@Seq<Pair<Int, String>> -> Int: match { #(Pair[a, _], _r) => a + (r ~ firsts); _ => 0 }
#((1, "a") ~ Pair, (2, "b") ~ Pair) ~ firsts ~ outln
// trait の値を、実装した型のパターンで分ける
let Named: trait { let name@Self -> String }
let Cat: [n@String] { @Named { impl let name: { self | $n } } }
let Bot: [id@Int] { @Named { impl let name: { self | "bot" } } }
let show@Named -> String: match { Cat[n] => "猫 " + n; Bot[i] | i > 9 => "新しい"; x => x$name }
#("a" ~ Cat ~ show, 10 ~ Bot ~ show, 1 ~ Bot ~ show) ~ outln
// 外の変数、クロージャ、var
var hits: 0
let limit: 2
let fs: #(1, 2, 3)$map { v | v ~ match { x | { hits: hits + 1; x > limit } ~ { f | unit ~ f } => { u | x * 10 }; x => { u | -x } } } ~ collect
fs$map { f | unit ~ f } ~ outln
hits ~ outln
// 末尾の再帰
let count@Int -> Seq<Int> -> Int: { acc, xs | xs ~ match { #() => acc; #(x, _t) | x > 0 => (acc + 1, t) ~ count; #(_, _t) => (acc, t) ~ count } }
(0, (0..<30000)$map { i | i % 3 } ~ collect) ~ count ~ outln
// 枝の中の return
let g@Int -> String: { n | n ~ match { x | x > 3 => { return "大" }; _ => unit }; "小" }
(5 ~ g, 1 ~ g) ~ seq ~ outln
// JSON
let who@Json -> String: match {
    Json.Obj[#("type": Json.Str["user"], "name": Json.Str[n])] => "ユーザー " + n
    Json.Obj[#("tags": Json.Arr[#(Json.Str[t], _r)])] => "札 " + t + " ほか " + r$size
    Json.Arr[xs] | xs$isEmpty => "空の配列"
    _ => "ほか"
}
#("{\"id\": 1, \"type\": \"user\", \"name\": \"Ann\"}", "{\"tags\": [\"a\", 2]}", "[]", "3") ~ for { s | (s ~ Json.parse)$get ~ who ~ outln }
// レコードが列でもあるとき
#(1, 2, 3)$map { x | x * 2 } ~ match { #(a, _m, b) => a + b + m$size; _ => 0 } ~ outln
"x" ~ match { "y" => 1; s | s$length = 1 => 2; _ => 3 } ~ outln
