// Hash と AutoHash は、どちらか片方だけを実装してください
let A: [n@Int] {
    @AutoHash
    @Hash { impl let hash: { self | $n } }
}
