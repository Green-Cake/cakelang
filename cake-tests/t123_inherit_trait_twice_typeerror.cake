// 型エラー: U がすでに Tr を実装しているので、@Tr を付けずに、本体に impl let を直接書いてください
let Tr: trait { let m@Self -> Int }
let U: [a@Int] { @Tr { impl let m: { self | 1 } } }
let S: [a@Int] <- U[a] { @Tr { impl let m: { self | 2 } } }
