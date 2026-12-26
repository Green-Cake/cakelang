let Box<T!>: trait { let get@Self -> T! }
let A: [n@Int] { @Box<Int> { impl let get: { self | "a" } } }
