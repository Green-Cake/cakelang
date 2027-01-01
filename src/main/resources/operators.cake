// + - * / と表示を、自分の型で使うための trait。
// @Add { … } のように書いたファイルでは、自動で読み込まれる（use はいらない）。
//
//   let Vec: [x@Double, y@Double] {
//       @Add { impl let add: { o, self | ($x + o$x, $y + o$y) ~ Vec } }
//   }
//   ((1.0, 2.0) ~ Vec) + ((3.0, 4.0) ~ Vec)

// 右辺や結果が自分と違う型なら、@Add<右辺, 結果> と書く（Add、Sub、Mul、Div。右辺の型を変えて、いくつでも書ける）
//   @Sub<Period, Self> { impl let sub: { p, self | … } }      date - period
//   @Sub<Self, Period> { impl let sub: { o, self | … } }      date - date
let Add: trait { let add@Self -> Self -> Self }      // a + b は b ~ a$add
let Sub: trait { let sub@Self -> Self -> Self }      // a - b
let Mul: trait { let mul@Self -> Self -> Self }      // a * b
let Div: trait { let div@Self -> Self -> Self }      // a / b
let Neg: trait { let neg@Self -> Self }              // -a

// a = b、a != b（なければ、フィールドどうしを比べる）。Java の equals にもなるので、
// distinct、groupBy、java.util.HashMap のキーなどでも同じ比べ方になる。
// Hash か AutoHash も一緒に実装すること。なければ警告が出て、hashCode はどの値も 0 になる（正しく動くが、値が多いと遅い）
let Eq: trait { let eq@Self -> Self -> Bool }

// a < b、a <= b、a > b、a >= b と、sort、min、max。b ~ a$compare は、a が小さければ負、同じなら 0、大きければ正。
// Java の Comparable にもなるので、java.util.TreeMap のキーなどにも使える
let Ord: trait { let compare@Self -> Self -> Int }

// Java の hashCode。等しい値どうしでは、必ず同じ数にすること。
// @AutoHash と書くと、すべてのフィールドから計算する Hash の実装をコンパイラが作る
// （どのフィールドも等しくないと等しくならない eq に使う。一部のフィールドだけを比べる eq などでは、@Hash に自分で書く）
let Hash: trait { let hash@Self -> Int }

// 数との掛け算と割り算: a * 2 と 2 * a は 2.0 ~ a$scale、a / 2 は 2.0 ~ a$unscale
let Scale: trait {
    let scale@Double -> Self -> Self
    let unscale@Double -> Self -> Self: { k, self | (1.0 / k) ~ self$scale }
}

// 値を文字列にしたとき（outln や "" + a）の表し方
let Show: trait { let show@Self -> String }

// a#k … k ~ a$at。なければエラーにする
let At<K!, V!>: trait { let at@K! -> Self -> V! }
