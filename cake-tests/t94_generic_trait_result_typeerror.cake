let Box<T!>: trait { let get@Self -> T! }
let A: [s@A!] { @Box<A!> { impl let get: { self | $s } } }
let n@Int: ("a" ~ A)$get
