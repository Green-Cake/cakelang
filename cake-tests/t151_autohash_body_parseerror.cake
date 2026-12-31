// AutoHash の { } の中には何も書けません
let A: [n@Int] { @AutoHash { impl let hash: { self | $n } } }
