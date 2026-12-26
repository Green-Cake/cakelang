use java.awt.Color
use java.awt.BasicStroke
use java.awt.geom.*
use java.util.Map
use java.util.ArrayList

((255, 0, 16) ~ Color)$getBlue ~ outln
Color.RED$getRed ~ outln
((2.5, 1, 1) ~ BasicStroke)$getLineWidth ~ outln
// 入れ子のクラスと .*
((1, 2, 3, 4) ~ Line2D.Double)$getX2 ~ outln
Arc2D.PIE ~ outln
// 型として
let red: { c@Color | c$getRed }
(Color.ORANGE ~ red) ~ outln
let Pixel: [at@Point2D.Double, color@Color]
(((1, 2) ~ Point2D.Double, Color.BLACK) ~ Pixel)$at$getY ~ outln
let e@Map.Entry: ("k", 5) ~ java.util.AbstractMap.SimpleEntry
e$getKey ~ outln
(Color.RED, Color) ~ is ~ outln
let show<Color>: { c | "色" }
let show<Int>: { n | "数" }
(Color.RED ~ show) ~ outln
(unit ~ ArrayList<>)$size ~ outln
(16 ~ ArrayList)$isEmpty ~ outln

// ブロックの中だけ
let f: { n |
    use java.math.BigInteger
    use java.util.concurrent.atomic.AtomicInteger
    let a: n ~ AtomicInteger
    a$incrementAndGet
}
(4 ~ f) ~ outln
namespace N {
    use java.math.*
    let big: { s | (2 ~ (s ~ BigInteger)$pow) }
}
("12345678901" ~ N.big) ~ outln

// 引数や内側の let が優先
let g: { Color | Color + 1 }
(1 ~ g) ~ outln
let h: { x |
    let Color: x * 2
    Color
}
(4 ~ h) ~ outln
