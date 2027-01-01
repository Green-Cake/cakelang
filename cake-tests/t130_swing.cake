// swing.cake の部品（画面を出さずに確かめられるもの）と、ファイルの読み書き
("java.awt.headless", "true") ~ java.lang.System.setProperty
use `swing`
use `file`
use java.awt.image.BufferedImage

let b: ("押す", { e | "押された" ~ outln }) ~ Swing.button
b$doClick
b$getText ~ outln
(#(b, ("もう 1 つ", { e | unit }) ~ Swing.button) ~ Swing.bar)$getComponentCount ~ outln

let a: 14 ~ Swing.textArea
"abc" ~ a$setText
a$getText ~ outln

let left: 12 ~ Swing.textArea
let p: (left ~ Swing.scroll, b, 0.5) ~ Swing.columns
p$getResizeWeight ~ outln

// 大きい画像は半分ずつ縮める
let img: (800, 400, BufferedImage.TYPE_INT_RGB) ~ BufferedImage
let small: (img, 0.2) ~ Swing.shrink
(small$getWidth, small$getHeight) ~ seq ~ outln
((img, 0.7) ~ Swing.shrink)$getWidth ~ outln

// 画像は枠の中に収め、余白は背景のまま
let view: unit ~ Swing.imageView
(100, 100) ~ view$setSize
let red: java.awt.Color.RED
let src: (200, 100, BufferedImage.TYPE_INT_RGB) ~ BufferedImage
let g: src$createGraphics
red ~ g$setColor
(0, 0, 200, 100) ~ g$fillRect
src ~ view$display
let shot: (100, 100, BufferedImage.TYPE_INT_RGB) ~ BufferedImage
shot$createGraphics ~ view$paint
(((50, 50) ~ shot$getRGB) = red$getRGB) ~ outln
(((50, 10) ~ shot$getRGB) = red$getRGB) ~ outln

// 画像を円弧に並べる部品: 選んだ画像は中央に大きく、前後の画像は左右の下に小さく半透明で出る
let c: Swing.dark ~ Swing.carousel
(600, 700) ~ c$setSize
let pic: { col@java.awt.Color |
    let i: (800, 500, BufferedImage.TYPE_INT_RGB) ~ BufferedImage
    let pen: i$createGraphics
    col ~ pen$setColor
    (0, 0, 800, 500) ~ pen$fillRect
    i
}
#(java.awt.Color.RED, java.awt.Color.GREEN, java.awt.Color.BLUE) ~ for { x@java.awt.Color | (x ~ pic) ~ c$push }
(c$count, c$index) ~ seq ~ outln
-1 ~ c$step
-5 ~ c$step                                 // 範囲の外なら動かない
c$index ~ outln
(600 ~ toLong) ~ java.lang.Thread.sleep     // 動き終わるまで待つ
c$position ~ outln
let look: { x@Int, y@Int |
    let s: (600, 700, BufferedImage.TYPE_INT_RGB) ~ BufferedImage
    s$createGraphics ~ c$paint
    ((x, y) ~ s$getRGB) ~ java.awt.Color<Int>
}
(((300, 259) ~ look) = java.awt.Color.GREEN) ~ outln
let sideRed: ((105, 567) ~ look)$getRed
let sideBlue: ((495, 567) ~ look)$getBlue
(sideRed > 100 && (sideRed < 200), sideBlue > 100 && (sideBlue < 200)) ~ seq ~ outln
(300, 259) ~ c$press                        // 中央を押しても変わらない
c$index ~ outln
(495, 567) ~ c$press
c$index ~ outln

// 動きは from から to へ。途中は半分より先まで進んでいる
let m: (0.0, 1, 0 ~ toLong) ~ Swing.Motion
((0 ~ toLong) ~ m$at, ((210000000 ~ toLong) ~ m$at) > 0.5, (900000000 ~ toLong) ~ m$at) ~ seq ~ outln

// 配色と、キーを外側に譲ること
let t: 12 ~ Swing.textArea ~ Swing.dark$text
(t$getBackground = Swing.dark$surface, t$getForeground = Swing.dark$ink) ~ seq ~ outln
("ctrl LEFT", t) ~ Swing.releaseKey
(("ctrl LEFT" ~ javax.swing.KeyStroke.getKeyStroke) ~ t$getInputMap$get) ~ outln

let path: ("java.io.tmpdir" ~ java.lang.System.getProperty) + "/cake_text_test.txt"
("1 行目\n日本語" ~ (path ~ Path)$write)$get
(path ~ Path)$read$get ~ outln
