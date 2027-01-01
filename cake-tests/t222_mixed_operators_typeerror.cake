// エラーの行: 6, 8, 9, 10
let P: [n@Int]
let D: [d@Int] {
    @Sub<P, Self> { impl let sub: { p, self | ($d - p$n) ~ Self } }
    @Sub<Self, P> { impl let sub: { o, self | ($d - o$d) ~ P } }
    @Add<P, Self> { impl let add: { o, self | 1 } }
}
(1 ~ D) - 3 ~ outln
((1 ~ D) - (1 ~ P))$n ~ outln
(1 ~ D) * (1 ~ P) ~ outln
