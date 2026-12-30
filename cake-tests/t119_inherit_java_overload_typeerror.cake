// 型エラー: ArrayList の remove はいくつもあるので、引数の型を書いてください（例: { x@Int, self | … }）
let S: [a@Int] <- java.util.ArrayList[] { impl let remove: { x, self | true } }
