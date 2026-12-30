// swing.cake の部品（画面を出さずに確かめられるもの）と、ファイルの読み書き
("java.awt.headless", "true") ~ java.lang.System.setProperty
use `swing`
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

let path: ("java.io.tmpdir" ~ java.lang.System.getProperty) + "/cake_text_test.txt"
(path, "1 行目\n日本語") ~ IO.writeText
(path ~ IO.readText) ~ outln
