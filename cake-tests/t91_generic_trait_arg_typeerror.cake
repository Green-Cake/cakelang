let Box<T!>: trait { let get@Self -> T! }
let A: [n@Int] { @Box<Int> { impl let get: { self | $n } } }
let f@Box<String> -> String: { b | b$get }
(1 ~ A) ~ f ~ outln
