// @Sub と @Sub<…> は一緒に書けません
let P: [n@Int]
let D: [d@Int] {
    @Sub { impl let sub: { o, self | self } }
    @Sub<P, Self> { impl let sub: { p, self | self } }
}
