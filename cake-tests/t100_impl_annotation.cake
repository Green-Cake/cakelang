// impl let に型を書く: trait の型に合っていればよい
let Shape: trait {
    let area@Self -> Double
    let scaled@Double -> Self -> Shape
    let tag@Self -> _
    let name: { self | "shape" }
}
let Circle: [r@Double] {
    @Shape {
        impl let area@Self -> Double: { self | 3.0 * $r * $r }
        impl let scaled@Double -> Self -> Circle: { k, self | ($r * k) ~ Circle }  // Circle は Shape を実装している
        impl let tag@Self -> Int: { self | 1 }
        impl let name@Self -> String: { self | "circle" }
    }
}
let c: 1.0 ~ Circle
c$area ~ outln
(2.0 ~ c$scaled)$r ~ outln
c$tag + 1 ~ outln
c$name ~ outln
let double@Shape -> Shape: { s | 2.0 ~ s$scaled }
(c ~ double)$area ~ outln

// 型引数、Maybe、値のメンバー
let Box<T!>: trait {
    let get@Self -> T!
    let find@Int -> Self -> T!?
    let size@Int
}
let Cell: [value@A!] {
    @Box<A!> {
        impl let get@Self -> A!: { self | $value }
        impl let find@Int -> Self -> A!?: { i, self | i = 0 ~ if { $value } }
        impl let size@Int: 1
    }
}
let b: "a" ~ Cell
b$get ~ outln
(0 ~ b$find, 1 ~ b$find) ~ seq ~ outln
b$size + 1 ~ outln
