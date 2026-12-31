use `matrix`
let f@String -> Int: match { [| r x c |] => r; _ => 0 }   // String は行列ではない
("a" ~ f) ~ outln
