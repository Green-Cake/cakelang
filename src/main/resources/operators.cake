// + - * / と表示を、自分の型で使うための trait。
// @Add { … } のように書いたファイルでは、自動で読み込まれる（use はいらない）。
//
//   let Vec: [x@Double, y@Double] {
//       @Add { impl let add: { o, self | ($x + o$x, $y + o$y) ~ Vec } }
//   }
//   ((1.0, 2.0) ~ Vec) + ((3.0, 4.0) ~ Vec)

let Add: trait { let add@Self -> Self -> Self }      // a + b は b ~ a$add
let Sub: trait { let sub@Self -> Self -> Self }      // a - b
let Mul: trait { let mul@Self -> Self -> Self }      // a * b
let Div: trait { let div@Self -> Self -> Self }      // a / b
let Neg: trait { let neg@Self -> Self }              // -a

let Eq: trait { let eq@Self -> Self -> Bool }        // a = b、a != b（なければ、フィールドどうしを比べる）

// 数との掛け算と割り算: a * 2 と 2 * a は 2.0 ~ a$scale、a / 2 は 2.0 ~ a$unscale
let Scale: trait {
    let scale@Double -> Self -> Self
    let unscale@Double -> Self -> Self: { k, self | (1.0 / k) ~ self$scale }
}

// 値を文字列にしたとき（outln や "" + a）の表し方
let Show: trait { let show@Self -> String }
