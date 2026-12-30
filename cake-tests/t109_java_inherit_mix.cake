// Java の親と、Cake の継承・trait の組み合わせ
use java.util.ArrayList
use java.awt.image.BufferedImage

// protected のメソッドの上書きと super（描画）
let Dot: [size@Int] <- javax.swing.JPanel[] {
    impl let paintComponent: { g, self |
        g ~ super$paintComponent
        (g, super) ~ Super.paintComponent
        java.awt.Color.RED ~ g$setColor
        (0, 0, $size, $size) ~ g$fillRect
    }
}
let img: (20, 20, BufferedImage.TYPE_INT_RGB) ~ BufferedImage
let d: 5 ~ Dot
(20, 20) ~ d$setSize
img$getGraphics ~ d$paint
((2, 2) ~ img$getRGB) = ((10, 10) ~ img$getRGB) ~ outln
java.awt.Color.RED$getRGB = ((2, 2) ~ img$getRGB) ~ outln

// interface を実装した型の継承
let Job: [n@Int] {
    @java.lang.Runnable { impl let run: { self | ("job " + self$label) ~ outln } }
    let label: { self | "J" + $n }
}
let Big: [n@Int] <- Job[n] { impl let label: { self | "big " + super$label } }
let Quiet: [n@Int] <- Job[n] { impl let run: { self | ("quiet " + $n) ~ outln; super$run } }
let go@java.lang.Runnable -> Unit: { r | r$run; unit }
1 ~ Job ~ go
2 ~ Big ~ go
3 ~ Quiet ~ go
let th: (4 ~ Quiet) ~ java.lang.Thread
th$start
th$join

// 引数の型を書いて、同じ名前のメソッドから選ぶ。trait も実装する
let Sized: trait { let count@Self -> Int; let twice: { self | self$count * 2 } }
let Log: [tag@String] <- ArrayList[] {
    impl let remove: { i@Int, self | ($tag + " remove " + i) ~ outln; i ~ super$remove }
    @Sized { impl let count: { self | self$size } }
    let me@Super -> Int: { s | s$size }
}
let l: "log" ~ Log
"a" ~ l$add
"b" ~ l$add
0 ~ l$remove ~ outln
l ~ outln
l$twice ~ outln
(l ~ [tag: "new"])$tag ~ outln
l ~ Log.me ~ outln
let total@java.util.Collection -> Int: { c | c$size }
l ~ total ~ outln

// self ~ Super.m は、上書きした方を呼ぶ
let A: [] <- java.lang.Object[] {
    impl let hashCode: { self | 42 }
    impl let toString: { self | "A" + (self ~ Super.hashCode) }
}
(unit ~ A) ~ outln

// 数の戻り値と引数
let Num: [v@Double] <- java.lang.Number[] {
    impl let intValue: { self | $v ~ toInt }
    impl let longValue: { self | $v ~ toLong }
    impl let floatValue: { self | $v ~ toFloat }
    impl let doubleValue: { self | $v }
}
(2.9 ~ Num)$intValue ~ outln
(2.9 ~ Num)$byteValue ~ outln
