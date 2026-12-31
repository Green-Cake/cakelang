// Seq どうしの = は、中身を比べる
#(1, 2) = #(1, 2) ~ outln
#(1, 2) != #(1, 2) ~ outln
#(1, 2) = #(1, 3) ~ outln
#(1, 2) = #(1, 2, 3) ~ outln
#(1, 2, 3) = #(1, 2) ~ outln
#() = #() ~ outln
#(1, 2.0) = #(1.0, 2) ~ outln            // 要素は = と同じ規則で比べる
#(#(1), #("a", "b")) = #(#(1), #("a", "b")) ~ outln
#(1, 2) = "12" ~ outln

// 作り方が違っても、中身が同じなら等しい
let xs: #(1, 2, 3)
(xs ~ collect) = xs ~ outln
((1, 2) ~ seq) + 3 = xs ~ outln
1 + #(2, 3) = xs ~ outln
xs$map { x | x * 2 } = #(2, 4, 6) ~ outln
#(1, 5, 2, 6, 3) ~ filter { x | x < 4 } ~ { ys | ys = xs ~ outln }
xs$reverse = #(3, 2, 1) ~ outln
(1..3) = xs ~ outln
xs = (1..3) ~ outln
xs = (1..4) ~ outln
(1..3) = (1..<4) ~ outln

// レコード、enum、Maybe の中の Seq
let Team: [name@String, members@Seq<String>]
(("a", #("x", "y")) ~ Team) = (("a", #("x", "y")) ~ Team) ~ outln
(("a", #("x", "y")) ~ Team) = (("a", #("x")) ~ Team) ~ outln
let E: enum { A[xs@Seq<Int>]; B }
(#(1) ~ E.A) = (#(1) ~ E.A) ~ outln
(#(1) ~ Maybe.Value) = (#(1) ~ Maybe.Value) ~ outln

// 違う要素が見つかれば、その先は計算しない
let say: { x@Int | "計算 " + x ~ outln; x }
#(1 ~ say, 2 ~ say, 3 ~ say) = #(1, 9, 3) ~ outln

// $contains、$indexOf、$distinct、$groupBy、Java の HashMap も同じ
let ps: #(#(1, 2), #(3), #(1, 2.0), 1..2 ~ collect)
#(3) ~ ps$contains ~ outln
#(3) ~ ps$indexOf ~ outln
ps$distinct ~ outln
(xs$groupBy { x | #(x % 2) }) ~ outln
let m: unit ~ java.util.HashMap<>
(#(1, 2), "見つかった") ~ m$put
#(1, 2) ~ m$get ~ outln

// @Seq を実装したレコードは、レコードとして比べる
let Up: [n@Int] {
    @Seq<Int> { impl let iterator: { self | #(1, 2)$iterator } }
}
(1 ~ Up) = (1 ~ Up) ~ outln
(1 ~ Up) = (2 ~ Up) ~ outln
(1 ~ Up) = #(1, 2) ~ outln
#(1, 2) = (1 ~ Up) ~ outln
(1 ~ Up) ~ collect ~ { ys | ys = #(1, 2) ~ outln }
