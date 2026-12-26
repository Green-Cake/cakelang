// <型> を書かない Java のコンストラクタ
((2.5, 1, 1) ~ java.awt.BasicStroke)$getLineWidth ~ outln
((2, 1, 1) ~ java.awt.BasicStroke)$getLineWidth ~ outln
("a.txt" ~ java.io.File)$getName ~ outln
(("dir", "b.txt") ~ java.io.File)$getName ~ outln
("dir" ~ java.io.File, "c.txt") ~ java.io.File ~ { f | f$getName ~ outln }
let SB: java.lang.StringBuilder
let sb: "ab" ~ SB
("cd" ~ sb$append) ~ outln
(unit ~ SB)$length ~ outln
(16 ~ SB)$length ~ outln
// 型の分からない引数（実行時に選ぶ）
let mk: { x | x ~ SB }
("xyz" ~ mk)$length ~ outln
(100 ~ mk)$length ~ outln
// 引数を1つずつ
let c3: 20 ~ (10 ~ java.awt.Point)
c3 ~ outln
// 関数として渡す
let fs: ("p.txt", "q.txt") ~ seq
((java.io.File, fs) ~ map ~ map { f | f$getName }) ~ outln
({ f | f$getName } ~ (java.io.File ~ fs$map)$map) ~ outln
// これまでの書き方
(("ff", 16) ~ java.math.BigInteger) ~ outln
("12" ~ java.math.BigInteger<String>) ~ outln
namespace N { let P: java.awt.Point }
((1, 2) ~ N.P)$getX ~ outln
(_, 7) ~ java.awt.Point ~ { f | (3 ~ f) ~ outln }
"zz" ~ java.math.BigInteger
