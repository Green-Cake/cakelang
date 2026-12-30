// 型エラー: f: self までの引数の数が、U の f と違います
let U: [a@Int] { let f: { self | 1 } }
let S: [a@Int] <- U[a] { impl let f: { x, self | 1 } }
