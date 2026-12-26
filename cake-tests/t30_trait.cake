let IPrintable: trait {
    let print@Self -> Unit
    let println: { self | self$print; unit ~ outln } // default
}

let Person: [name@String, age@Int] {
    @IPrintable {
        impl let print: { self | ($name, ", ", $age) ~ out; unit }
    }
}

let Dog: [name@String] {
    @IPrintable {
        impl let print: { self | ("Dog ", $name) ~ out; unit }
        impl let println: { self | ("[", $name, "]") ~ out; unit ~ outln }
    }
}

let p: ("Alice", 30) ~ Person
p$println
let d: "Pochi" ~ Dog
d$println
((p, IPrintable) ~ is) ~ outln
((1, IPrintable) ~ is) ~ outln
let show@IPrintable -> Unit: { x | x$println }
p ~ show
d ~ show
#(p, d) ~ collect ~ for { x | x$println }

// 引数のあるメンバーと、既定の実装から別のメンバーを呼ぶ
let Shape: trait {
    let area@Self -> Double
    let scaled@Double -> Self -> Double
    let describe: { self | "area=" + self$area }
}
let Rect: [w@Double, h@Double] {
    @Shape {
        impl let area: { self | $w * $h }
        impl let scaled: { k, self | $area * k * k }
    }
}
let Circle: [r@Double] {
    @Shape {
        impl let area: { self | 3.0 * $r * $r }
        impl let scaled: { k, self | $area * k * k }
        impl let describe: { self | "circle r=" + $r }
    }
}
let shapes: #((2.0, 3.0) ~ Rect, 1.0 ~ Circle) ~ collect
shapes ~ for { s | s$describe ~ outln }
let total@Shape -> Double -> Double: { s, k | k ~ s$scaled }
((2.0, 3.0) ~ Rect, 2.0) ~ total ~ outln
p ~ IPrintable.println
