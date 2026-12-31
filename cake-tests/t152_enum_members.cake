// enum の本体に、共通のメンバーと trait の実装を書く
let Named: trait {
    let name@Self -> String
    let hello@Self -> String: { self | "hello, " + self$name }
}
let Shape: enum {
    Circle[r@Double] {
        impl let area: { self | 3.0 * $r * $r }
        impl let sides: 0
    }
    Rect[w@Double, h@Double] {
        impl let area: { self | $w * $h }
        impl let sides: 4
        impl let describe: { self | "rect / " + super$describe }
        impl let scaled: { k, self | ($w * k, $h * k) ~ Shape.Rect }
        let isSquare: { self | $w = $h }
    }
    Dot { impl let area: { self | 0.0 }; impl let sides: 0 }

    // 値のない let は、バリアントごとに実装する
    let area@Self -> Double
    let sides@Int
    // 既定のメンバー（上書きしてもよい）
    let describe: { self | self$name + " " + self$area }
    let scaled@Double -> Self -> Self: { k, self | self ~ match {
        Circle[r] => (r * k) ~ Self.Circle
        Rect[w, h] => (w, h) ~ Self.Rect
        Dot => Self.Dot
    } }
    let bigger@Self -> Self -> Self: { o, self | (o$area > self$area) ~ if { o } { self } }
    // self を受け取らないもの
    let unitCircle: 1.0 ~ Self.Circle
    let total@Seq<Self> -> Double: { xs | (0.0, { a@Double, s@Self | a + s$area }) ~ xs$fold }

    @Named { impl let name: { self | self ~ match { Circle[_] => "circle"; Rect[_, _] => "rect"; Dot => "dot" } } }
    @java.lang.Runnable { impl let run: { self | ("run " + self$name) ~ outln } }
}
let c: 2.0 ~ Shape.Circle
let r: (2.0, 3.0) ~ Shape.Rect
let all: #(c, r, Shape.Dot)
all$map { s | s$area } ~ outln
all$map { s | s$sides } ~ outln
all$map { s | s$describe } ~ outln
all$map { s | s$hello } ~ outln
(all$map { s | 2.0 ~ s$scaled }) ~ outln
((r ~ c$bigger), (c ~ r$bigger)) ~ seq ~ outln
r$isSquare ~ outln
Shape.unitCircle ~ outln
(all ~ Shape.total) ~ outln

// E.m は、値のバリアントの実装を呼ぶ
(Shape.area ~ all$map) ~ outln
(Shape.describe ~ all$map) ~ outln
(r ~ Shape.describe) ~ outln

// 型のある場所
let areaOf@Shape -> Double: { s | s$area + 1 }
(r ~ areaOf, Shape.Dot ~ areaOf) ~ seq ~ outln
let greet@Named -> String: { n | n$hello + "!" }
let asShape@Shape -> String: { s | s ~ greet }
(c ~ greet, r ~ asShape) ~ seq ~ outln
(c, Named) ~ is ~ outln
let start@Shape -> Unit: { s | let t: s ~ java.lang.Thread; t$start; t$join; unit }
r ~ start
c$run
