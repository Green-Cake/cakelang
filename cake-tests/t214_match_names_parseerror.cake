// パターンの中で名前が重複しています
let P: [a@Int, b@Int]
(1, 2) ~ P ~ match { P[x, x] => 0; _ => 1 } ~ outln
