// 値を包む型に共通の trait。T? と Result<T> も、この trait を実装した型として扱える。
// @Box { … } や Box<Int> のように書いたファイルでは、自動で読み込まれる（use はいらない）。
//
//   let Loading<T!>: enum {
//       Done[value@T!]
//       Waiting
//       @Box<T!> {
//           impl let wrap: { v | v ~ Self.Done }
//           impl let unwrap: match { Done[v] => v; Waiting => Maybe.Null }
//       }
//   }
//   let x@Loading<Int>: 5   // 型が Loading の場所に渡した値は、wrap で包まれる
//   x ? 0                   // 値があれば取り出し、なければ右辺

let Box<T!>: trait {
    let wrap@T! -> Self       // 値を包む
    let unwrap@Self -> T!?    // 値を取り出す（なければ Maybe.Null）
    // 値を取り出す。なければエラー（Result なら、受け止めた例外を投げ直す）
    let get@Self -> T!: { self | self$unwrap ? ({ "値がありません: " + self } ~ panic) }
}
