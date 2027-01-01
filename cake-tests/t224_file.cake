// file.cake: 場所、読み書き、フォルダー
use `file`
let dir: (unit ~ Path.makeTemp)$get
let p: dir / "memo.txt"
("こんにちは" ~ p$write)$get
("\n次" ~ p$append)$get
p$read ? "" ~ outln
p$readLines$get ~ outln
p$size$get ~ outln
(p$name, p$stem, p$ext) ~ seq ~ outln
("a/memo.tar.gz" ~ Path)$stem ~ outln
(".git" ~ Path)$ext + "|" ~ outln
("a" ~ Path) / "b" / ("c" ~ Path) ~ outln
("a/b" ~ Path)$parent ~ outln
("a" ~ Path)$parent ~ outln
("a/../b" ~ Path)$absolute$name ~ outln
"png" ~ ("x/y.txt" ~ Path)$withExt ~ outln
(dir / "s" / "t")$makeDirs$get
(#(1, 2) ~ (dir / "s" / "t" / "n.txt")$writeLines)$get
(dir$list$get$map { f | f$name }) ~ outln
(dir$walk$get$map { f | f$name }) ~ outln
((dir / "m2.txt") ~ p$copyTo)$get
((dir / "m2.txt") ~ p$copyTo) ~ match { Value[_] => "写した"; Error[e] => "ある" } ~ outln
((dir / "m3.txt") ~ p$moveTo)$get
(p$exists, (dir / "m3.txt")$isFile, dir$isDir) ~ seq ~ outln
p$read ~ match { Value[_] => "?"; Error[e] => (e, java.nio.file.NoSuchFileException) ~ is ~ str } ~ outln
dir$delete ~ match { Value[_] => "消えた"; Error[_] => "空でない" } ~ outln
(dir / "m3.txt")$modified$get > ((2026, 1, 1) ~ Date ~ { d | (0, 0) ~ d$at }) ~ outln
dir$deleteAll$get
dir$exists ~ outln
("a/b" ~ Path) = ("a" ~ Path) / "b" ~ outln
#("b" ~ Path, "a" ~ Path)$sort ~ outln
