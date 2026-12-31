// @Ord: 型引数、継承、namespace、自分で書いた Comparable、ローカルな型
let Tagged: [n@Int, v@T!] { @Ord { impl let compare: { o, self | $n - o$n } } }
((1, "a") ~ Tagged) < ((2, "b") ~ Tagged) ~ outln
let Animal: [age@Int] { @Ord { impl let compare: { o, self | $age - o$age } } }
let Dog: [age@Int, n@String] <- Animal[age]
let Cat: [age@Int] <- Animal[age] { impl let compare: { o, self | o$age - $age } }
(((1, "x") ~ Dog) < (2 ~ Cat), (3 ~ Cat) < (2 ~ Cat)) ~ seq ~ outln
namespace N { let T: [a@Int] { @Ord { impl let compare: { o, self | $a - o$a } } } }
(1 ~ N.T) < (2 ~ N.T) ~ outln
let Own: [a@Int] {
    @Ord { impl let compare: { o, self | $a - o$a } }
    @java.lang.Comparable { impl let compareTo: { o, self | 0 } }
}
((1 ~ Own) < (2 ~ Own), (2 ~ Own) ~ (1 ~ Own)$compareTo) ~ seq ~ outln
let f: { u | let L: [a@Int] { @Ord { impl let compare: { o, self | $a - o$a } } }; #(2 ~ L, 1 ~ L)$min$get$a }
unit ~ f ~ outln
(5 ~ N.T) ~ { t@java.lang.Comparable | ((6 ~ N.T) ~ t$compareTo) ~ outln }
