// text.cake: 文字列、表、正規表現
use `text`
" a b  c "$words ~ outln
"a\r\nb\n"$rows$size ~ outln
(8 ~ "りんご"$fit) + "|" ~ outln
(8 ~ "りんご"$fitRight) + "|" ~ outln
(9 ~ "abc"$fitCenter) + "|" ~ outln
(1234567.891, 2) ~ Text.fixed ~ outln
(2.675, 2) ~ Text.fixed ~ outln
(-0.5, 0) ~ Text.plain ~ outln
(0.256, 1) ~ Text.percent ~ outln
#(#("品名", "値段"), #("りんご", 120), #("tea", 3000)) ~ Text.table ~ outln
("=" ~ "a=b=c"$before, "=" ~ "a=b=c"$after, "x" ~ "abc"$before, "x" ~ "abc"$after) ~ seq ~ outln
("pre" ~ "prefix"$dropPrefix, "fix" ~ "prefix"$dropSuffix) ~ seq ~ outln
("hello"$capitalize, "あいう"$reversed, 7 ~ "あいうえお"$shorten, 9 ~ "hello"$shorten) ~ seq ~ outln
"😀a"$width ~ outln
let r: "([a-z])([0-9]+)?" ~ Regex.of
"a1b22 c" ~ r$findAll ~ outln
("a1b22 c" ~ r$findAll)$map { m | m$groups } ~ outln
"?? x9" ~ r$find ~ match { Value[m] => (2 ~ m$group) + "@" + m$start; Null => "なし" } ~ outln
("x9" ~ r$matches, "x9!" ~ r$matches, "!x9" ~ r$test) ~ seq ~ outln
"a, b ,c" ~ ("\\s*,\\s*" ~ Regex.of)$split ~ outln
("$1", "a1b2") ~ ("[0-9]" ~ Regex.of)$replace ~ outln
({ m | "<" + m$text + ">" }, "a1b22") ~ ("[0-9]+" ~ Regex.of)$replaceBy ~ outln
"HELLO" ~ ("hello" ~ Regex.of)$ignoringCase$matches ~ outln
{ "(" ~ Regex.of } ~ try ~ match { Value[_] => "ok"; Error[_] => "書き方の間違い" } ~ outln
("é"$length, ("か" + "゙")$width) ~ seq ~ outln
