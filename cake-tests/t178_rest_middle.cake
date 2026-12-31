// 真ん中で残りを受け取る分解
let xs: #(1, 2, 3, 4)
let (a, _mid, z): xs
a + z ~ outln
mid ~ outln
mid$size ~ outln
let (p, q, _, r): xs
p + q + r ~ outln
let (h, _none, t): #("x", "y")
h + t ~ outln
none ~ outln
var (v, _w, u): xs
v: 10
w: #(7)
v + u + w$size ~ outln
let f@Seq<Int> -> Int: { ys |
    let (first, _rest, last): ys
    first * last + rest$size
}
#(3, 0, 0, 5) ~ f ~ outln
let g: { ys@_ |
    let (first, _rest, last): ys
    rest
}
#(1, 2, 3) ~ g ~ outln
// 要素が足りない
let (one, _x, two): #(1)
