// 条件の付いた枝だけでは、網羅したことにならない
let S: enum { C[r@Int]; N }
S.N ~ match { C[r] | r > 0 => 1; N => 2 } ~ outln
