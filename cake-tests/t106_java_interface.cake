// Java の interface を trait のように実装する
use java.util.Comparator
use java.util.ArrayList
use java.util.Collections

let Task: [name@String] {
    @java.lang.Runnable { impl let run: { self | ("run " + $name) ~ outln } }
    let twice: { self | self$run; self$run }
}
let task: "a" ~ Task
task$run
task$twice
let th: task ~ java.lang.Thread
th$start
th$join
(task, java.lang.Runnable) ~ is ~ outln

let ByLength: [sign@Int] {
    @Comparator<String> {
        impl let compare: { a, b, self | $sign * (a$length - b$length) }
    }
}
let xs: unit ~ ArrayList
("ccc") ~ xs$add
("a") ~ xs$add
("bb") ~ xs$add
(xs, 1 ~ ByLength) ~ Collections.sort
xs ~ outln
(xs, -1 ~ ByLength) ~ Collections.sort
xs ~ outln
// Java の default メソッドも使える
(xs, (1 ~ ByLength)$reversed) ~ Collections.sort
xs ~ outln

// 引数の型で、実装するメソッドを選ぶ
let Text: [s@String] {
    @java.lang.CharSequence {
        impl let length: { self | $s$length }
        impl let toString: { self | "Text " + $s }
        impl let charAt: { i, self | i ~ $s$charAt }
        impl let subSequence: { a, b, self | (a, b) ~ $s$substring }
    }
}
let sb: unit ~ java.lang.StringBuilder
let cs: "hello" ~ Text
(cs ~ java.lang.String.valueOf) ~ outln

// trait と interface の両方
let Named: trait { let label@Self -> String }
let Both: [n@Int] {
    @Named { impl let label: { self | "n" + $n } }
    @java.util.function.Supplier { impl let get: { self | $n } }
}
(3 ~ Both)$label ~ outln
(3 ~ Both)$get ~ outln
