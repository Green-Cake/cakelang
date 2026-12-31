use `text`
use `./text`

#("a": 1)#"a" ~ outln                      // 自動で読む dict.cake
let V: [x@Int] {
    @Add { impl let add: { o, self | $x + o$x ~ V } }   // operators.cake
}
(1 ~ V) + (2 ~ V) ~ outln
let orZero@Box<Int> -> Int: { b | b ? 0 }  // boxing.cake
(5 ~ Maybe.Value) ~ orZero ~ outln
("ab"$width, (3 ~ Text.spaces)$length) ~ seq ~ outln                  // 標準ライブラリの text
unit ~ myText ~ outln                      // ./text は、自分のファイル
use `./dict`
unit ~ myDict ~ outln
