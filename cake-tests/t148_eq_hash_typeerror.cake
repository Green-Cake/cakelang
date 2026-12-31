// hash は Int を返す
let A: [n@Int] {
    @Hash { impl let hash: { self | "a" + $n } }
}
(1 ~ A) ~ outln
