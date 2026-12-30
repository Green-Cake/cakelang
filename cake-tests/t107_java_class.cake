// Java のクラスの継承
use java.util.ArrayList
use java.util.TimerTask

let Counted: [label@String] <- ArrayList[] {
    impl let add: { x@_, self |
        ($label + " add " + x) ~ outln
        x ~ super$add
    }
    let count: { self | self$size }
}
let c: "c" ~ Counted
1 ~ c$add ~ outln
2 ~ c$add ~ outln
c$count ~ outln
c$size ~ outln
c$label ~ outln
c ~ outln
(c, java.util.List) ~ is ~ outln

// 引数を渡すコンストラクタと、protected のメソッド
let Cache: [max@Int] <- `java.util.LinkedHashMap`[16, 0.75, true] {
    impl let removeEldestEntry: { e, self | self$size > $max }
}
let m: 2 ~ Cache
("a", 1) ~ m$put
("b", 2) ~ m$put
"a" ~ m$get
("c", 3) ~ m$put
m ~ outln

// Java のクラスを継承した型を、さらに継承する
let Loud: [n@Int] <- Counted["loud" + n] {
    impl let add: { x@_, self | (x + "!") ~ super$add }
}
let l: 7 ~ Loud
"x" ~ l$add
l ~ outln
l$label ~ outln
l$n ~ outln

// 抽象クラス
let Tick: [n@Int] <- TimerTask[] {
    impl let run: { self | ("tick " + $n) ~ outln }
}
let tick@TimerTask: 5 ~ Tick
tick$run

// 例外の継承と、上書きしたメソッドを Java から呼ぶ
let Err: [code@Int] <- java.lang.RuntimeException["code " + code] {
    impl let toString: { self | "Err<" + super$getMessage + ">" }
}
let e: 9 ~ Err
e$getMessage ~ outln
(e ~ java.lang.String.valueOf) ~ outln

// 親のコンストラクタが上書きしたメソッドを呼ぶ
let Panel: [size@Int] <- javax.swing.JPanel[] {
    impl let updateUI: { self | ("updateUI " + $size) ~ outln; super$updateUI }
    impl let getPreferredSize: { self | ($size, $size) ~ java.awt.Dimension }
}
let p: 30 ~ Panel
p$getPreferredSize$getWidth ~ outln
(p, java.awt.Component) ~ is ~ outln
