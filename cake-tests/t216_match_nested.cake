// 入れ子のパターンを組み合わせて網羅したもの
let P: [a@Int, b@Int]
let S: enum { C[r@Int]; N; T[p@P, s@S] }
let f@S -> Int: match { C => 1; N => 2; T[P[x, y], C] => x + y; T[_, N] => 4; T[p: P[a: a]] => a }
let p: (10, 20) ~ P
#(1 ~ S.C, S.N, (p, 1 ~ S.C) ~ S.T, (p, S.N) ~ S.T, (p, (p, S.N) ~ S.T) ~ S.T)$map { s | s ~ f } ~ outln
let g@Bool -> Bool? -> Int: { a, b | b ~ match { Value[true] => 1; Value[false] => 2; Null => 3 } }
((true, true) ~ g, (true, false) ~ g, (true, Maybe.Null) ~ g) ~ seq ~ outln
