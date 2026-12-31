// 値のない let を実装していないバリアントがある
let E: enum { A[n@Int] { impl let f: { self | $n } }; B; let f@Self -> Int }
(1 ~ E.A)$f ~ outln
