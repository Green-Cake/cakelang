let id@T! -> T!: { x | x }
(5 ~ id) ~ outln
("s" ~ id) ~ outln
let Box: [v@A!]
let b: 3 ~ Box
(b$v + 1) ~ outln
let apply@(Int -> Int) -> Int -> Int: { f, x | x ~ f }
({ y | y + 100 }, 1) ~ apply ~ outln
