// @Seq<Int> の iterator が String を返す
let Names: [n@String] {
    @Seq<Int> { impl let iterator: { self | { $n ~ Maybe.Value } } }
}
