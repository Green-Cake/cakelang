let Shape: enum {
    Circle[r@Double]
    Rect[w@Double, h@Double]
    Dot
}
let area@Shape -> Double: match {
    Circle[r] => r * r * 3.14
    Rect[w, h] => w * h
}
(1.0 ~ Shape.Circle ~ area) ~ outln
