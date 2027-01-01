// ファイルを選ぶ画面の、一覧と拡張子（画面を出さずに確かめられるもの）
("java.awt.headless", "true") ~ java.lang.System.setProperty
use `swing`
use `file`

let root: (("java.io.tmpdir" ~ java.lang.System.getProperty) + "/cake_files_" + (unit ~ java.lang.System.nanoTime)) ~ java.io.File<String>
root$mkdir
let at: { s@String | (root, s) ~ java.io.File<java.io.File, String> }
#("sub", "Another", "x.cake") ~ for { s | (s ~ at)$mkdir }
#("b.cake", "A.CAKE", "memo.txt", "c.png", "cake") ~ for { s | ("" ~ ((s ~ at)$getPath ~ Path)$write)$get }
let names: { fs@Seq<java.io.File> | fs$map { f | f$getName } }

// フォルダーが先で、大文字と小文字は区別しない
(root, "cake") ~ Swing.filesIn ~ names ~ outln
(root, "png,txt") ~ Swing.filesIn ~ names ~ outln
// ないフォルダーは空
("nai" ~ at, "cake") ~ Swing.filesIn ~ outln

#("a", "a.png", "b.cake") ~ for { s | (s, "cake,txt") ~ Swing.withExt ~ outln }

// 一覧の 1 行
let cell: Swing.dark ~ Swing.FileCell
let list: unit ~ javax.swing.JList
(list, "sub" ~ at, 0, true, false) ~ cell$getListCellRendererComponent
(cell$getText, cell$getBackground = Swing.dark$selection, cell$getIcon$folder) ~ seq ~ outln
(list, "b.cake" ~ at, 1, false, false) ~ cell$getListCellRendererComponent
(cell$getText, cell$getBackground = Swing.dark$surface, cell$getIcon$folder) ~ seq ~ outln

root$listFiles ~ for { f@java.io.File | f$delete }
root$delete ~ outln
