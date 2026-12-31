// フィールドが共通のメンバーと同じ名前
let E: enum { A[f@Int]; let f: { self | 1 } }
(1 ~ E.A)$f ~ outln
