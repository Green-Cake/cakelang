// throws の付いた Java のメソッドとコンストラクタは Result を返す
("41" ~ java.lang.Integer.parseInt) ~ outln
("x" ~ java.lang.Integer.parseInt) ~ outln
1 + (("41" ~ java.lang.Integer.parseInt) ? 0) ~ outln
let parse: java.lang.Integer.parseInt<String>
(#("1", "x")$map { s | s ~ parse }) ~ outln
#("1", "x")$map { s | (s ~ parse) ? -1 } ~ outln
// コンストラクタ
("ないファイル.txt" ~ java.io.FileReader<String>) ~ match { Value[_] => "開けた"; Error[e] => ((e, java.io.FileNotFoundException) ~ is) ~ str } ~ outln
// 戻り値のないメソッド
(1L ~ java.lang.Thread.sleep) ~ outln
// throws のないメソッドの例外は、try で受け止める
{ (5, 9) ~ "abc"$substring } ~ try ~ match { Value[_] => "ある"; Error[_] => "範囲の外" } ~ outln
"abc"$length + 1 ~ outln
