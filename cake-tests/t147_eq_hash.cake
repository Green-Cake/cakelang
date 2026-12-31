// Eq と Hash（か AutoHash）を実装すると、Java の equals と hashCode にもなる
use `matrix`

let javaEquals@_ -> _ -> Bool: { a, b | (a, b) ~ java.util.Objects.equals }
let javaHash@_ -> Int: { a | a ~ java.util.Objects.hashCode }

// 分数: 約分して同じなら等しい
let gcd@Int -> Int -> Int: { a, b | b = 0 ~ if { a } { (b, a % b) ~ gcd } }
let Ratio: [n@Int, d@Int] {
    @Eq { impl let eq: { o, self | $n * o$d = o$n * $d } }
    @Hash { impl let hash: { self | let g: ($n, $d) ~ gcd; 31 * ($n / g) + $d / g } }
    @Show { impl let show: { self | $n + "/" + $d } }
}
let half: (1, 2) ~ Ratio
let same: (2, 4) ~ Ratio
let third: (1, 3) ~ Ratio
(half = same, (half, same) ~ javaEquals, (half ~ javaHash) = (same ~ javaHash), (half, third) ~ javaEquals) ~ seq ~ outln
((half, 1) ~ javaEquals, (1, half) ~ javaEquals, half$hash) ~ seq ~ outln

// Seq の関数と Java のコレクション
let rs@Seq<Ratio>: #(half, same, third, (3, 9) ~ Ratio, (3, 6) ~ Ratio)
rs$distinct ~ outln
rs$groupBy { r | r } ~ outln
rs$countBy { r | r } ~ outln
let names: unit ~ java.util.HashMap
(half, "半分") ~ names$put
(third, "三分の一") ~ names$put
(same, "半分（上書き）") ~ names$put
(names$size, ((5, 10) ~ Ratio) ~ names$get, ((1, 4) ~ Ratio) ~ names$containsKey) ~ seq ~ outln

// AutoHash: すべてのフィールドから、コンパイラが hash を作る
let Point: [x@Double, y@_, tags@Seq<String>, r@Ratio] {
    @Eq { impl let eq: { o, self | $x = o$x && $y = o$y && $r = o$r && $tags$size = o$tags$size && ({ i | ($tags#i) = (o$tags#i) } ~ (0..<$tags$size)$all) } }
    @AutoHash
}
let p1: (0.0, 1, #("a", "b"), half) ~ Point
let p2: (-0.0, 1.0, #("A", "B")$map { s | s$toLowerCase }, same) ~ Point     // = で等しければ、型や作り方が違っても同じ数になる
let p3: (0.0, 1, #("b", "a"), half) ~ Point
(p1 = p2, p1$hash = p2$hash, p1$hash = (p1 ~ javaHash), p1 = p3, p1$hash = p3$hash, #(p1, p2, p3)$distinct$size) ~ seq ~ outln
// 継承した型は、AutoHash を書いた型のフィールドだけを使う（親の値と等しいことがあるので）
let Base: [k@Int] {
    @Eq { impl let eq: { o, self | $k = o$k } }
    @AutoHash {}
}
let Child: [extra@String, k@Int] <- Base[k]
((5 ~ Base) = (("x", 5) ~ Child), (5 ~ Base)$hash = (("x", 5) ~ Child)$hash) ~ seq ~ outln
// 親の Hash を受け継ぐ型は、Eq だけを書いても警告しない
let Hashed: [n@Int] { @Hash { impl let hash: { self | $n } } }
let Heir: [n@Int] <- Hashed[n] { @Eq { impl let eq: { o, self | $n = o$n } } }
#(1 ~ Heir, 1 ~ Heir)$distinct$size ~ outln
// Hash だけなら、hashCode だけが変わる
let Only: [n@Int] { @Hash { impl let hash: { self | $n % 10 } } }
((13 ~ Only) ~ javaHash, #(3 ~ Only, 13 ~ Only, 3 ~ Only)$distinct$size) ~ seq ~ outln

// Eq を実装した型をフィールドに持つ、ふつうのレコード
let Pair: [a@Ratio, k@Int]
let p: (half, 1) ~ Pair
let q: (same, 1) ~ Pair
(p = q, (p, q) ~ javaEquals, (p ~ javaHash) = (q ~ javaHash), p = ((third, 1) ~ Pair)) ~ seq ~ outln

// 継承した型は、親の Eq を使う
let Tagged: [tag@String, x@Int, y@Int] <- Ratio[x, y]
let t: ("t", 4, 8) ~ Tagged
((t, half) ~ javaEquals, (half, t) ~ javaEquals, (t ~ javaHash) = (half ~ javaHash)) ~ seq ~ outln

// Java のクラスを継承した型。Eq がなければ Java の親のもの
let Job: [id@Int, note@String] <- java.lang.Thread[] {
    @Eq { impl let eq: { o, self | $id = o$id } }
    @Hash { impl let hash: { self | $id } }
}
let Plain: [id@Int] <- java.lang.Thread[]
let j: (7, "a") ~ Job
let k: (7, "b") ~ Job
(j = k, (j, k) ~ javaEquals, j ~ javaHash, (j, (8, "a") ~ Job) ~ javaEquals) ~ seq ~ outln
let plain: 1 ~ Plain
((plain, plain) ~ javaEquals, (plain, 1 ~ Plain) ~ javaEquals) ~ seq ~ outln

// 行列。0.0 と -0.0 は等しい
let a: [| 1, 0; 0, 1 |]
let b: [| 1, 0.0 * -1; 0, 1 |]
((a, b) ~ javaEquals, (a ~ javaHash) = (b ~ javaHash), #(a, b, 2 ~ Matrix.identity, 2 * a)$distinct$size) ~ seq ~ outln
let nan: 0.0 / 0 * a
((nan, nan) ~ javaEquals, nan = nan) ~ seq ~ outln
