// ないフィールド
let P: [a@Int, b@Int]
(1, 2) ~ P ~ match { P[q: 1] => 0; _ => 1 } ~ outln
