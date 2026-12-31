// 同じ場所の呼び出しでくり返し選んでも、いつも正しい候補になる（コンパイル版は、場所ごとに 4 つまで覚える）
let Animal: [name@String]
let Dog: [name@String, age@Int] <- Animal[name]
let Cat: [name@String] <- Animal[name]
let S: trait { let go@Self -> Int }
let R: [n@Int] { @S { impl let go: { self | $n } } }
let kind<_>: { x | "その他" }
let kind<Int>: { x | "Int" }
let kind<String>: { x | "String" }
let kind<Animal>: { x | "Animal" }
let kind<S>: { x | "S" }
let kind<Seq>: { x | "Seq" }
let ask: { v | v ~ kind }

// 5 種類以上の型を、2 回ずつ
let d: ("p", 3) ~ Dog
let vs@Seq: #(1, "a", d, 2.5, "c" ~ Cat, 7 ~ R, #(1, 2), true, 3)
(ask ~ vs$map) ~ outln
(ask ~ vs$map) ~ outln

// 後から候補を足すと、覚えた結果は使わない
let kind<Dog>: { x | "Dog" }
let kind<Double>: { x | "Double" }
(ask ~ vs$map) ~ outln

// 引数が 2 つ
let meet<Animal, Animal>: { x, y | "AA" }
let meet<Dog, Animal>: { x, y | "DA" }
let meet<Animal, Dog>: { x, y | "AD" }
let meet<Dog, Dog>: { x, y | "DD" }
let both: { x@Dyn, y@Dyn | (x, y) ~ meet }
let c: "c" ~ Cat
2 ~ repeat { i | ((d, d) ~ both, (d, c) ~ both, (c, d) ~ both, (c, c) ~ both) ~ seq ~ outln }

// 関数の中の候補は、呼ぶたびに別のもの
let local: { k@Int, v@Dyn |
    let g<Int>: { x | x + k }
    let g<String>: { x | x + k }
    v ~ g
}
let ls: #(#(10, 1), #(20, 1), #(30, "s"), #(40, 1))
({ p | (p#0, p#1) ~ local } ~ ls$map) ~ outln

// 型の本体を実行している途中（@S の実装より前）に選んでも、後の結果に残らない
let Late: [n@Int] {
    let early: 0 ~ Self ~ ask
    @S { impl let go: { self | $n } }
}
let l: 1 ~ Late
Late.early ~ outln
(l ~ ask) ~ outln

// 合う候補がないエラーは、覚えた結果があっても同じ
let only<Int>: { x | "Int" }
let only<String>: { x | "String" }
let pick: { v | v ~ only }
(1 ~ pick, "a" ~ pick, 2 ~ pick) ~ seq ~ outln
2.5 ~ pick ~ outln
