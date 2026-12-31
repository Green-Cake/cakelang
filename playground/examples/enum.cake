// enum は、決まった種類のどれかになる値です。
let Shape: enum {
    Circle[r@Double]
    Rect[w@Double, h@Double]
    Empty
}

// match は、種類ごとに分ける関数です。書き忘れた種類があると、実行の前にエラーになります。
let area@Shape -> Double: match {
    Shape.Circle[r]  => 3.14 * r * r
    Shape.Rect[w, h] => w * h
    Shape.Empty      => 0.0
}

let shapes: #(2.0 ~ Shape.Circle, (3.0, 4.0) ~ Shape.Rect, Shape.Empty)
shapes ~ for { s | (s ~ str) + " の面積は " + (s ~ area) ~ outln }
