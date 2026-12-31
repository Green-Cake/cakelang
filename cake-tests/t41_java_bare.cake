// バッククォートなしの Java のクラス
let SB: java.lang.StringBuilder<String>
let sb: "ab" ~ SB
sb ~ outln
(3, 4) ~ java.lang.Math.max ~ outln
java.lang.Math.PI ~ outln
("12" ~ java.lang.Integer.parseInt)$get + 1 ~ outln
java.lang.Integer.MAX_VALUE ~ outln

// 入れ子のクラス
let e: ("k", 5) ~ java.util.AbstractMap.SimpleEntry<java.lang.Object, java.lang.Object>
e$getKey ~ outln

// 型注釈
let cs@java.lang.CharSequence: "abcd"
cs$length ~ outln
let bad@Int: 1

// 引数の名前が優先される（java は変数）
let R: [x@Int]
let f: { java | (7 ~ R) ~ java.x }
(R ~ f) ~ outln

// バッククォートも今までどおり使える
(-3 ~ `java.lang.Math`.abs) ~ outln
