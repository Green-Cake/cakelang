// Eq を実装していますが、Hash がありません
let E: enum { A; B; @Eq { impl let eq: { o, self | true } } }
(E.A = E.B) ~ outln
