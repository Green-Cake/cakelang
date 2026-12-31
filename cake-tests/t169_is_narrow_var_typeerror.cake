// var は途中で変わりうるので、絞り込まない
let S: trait { let go@Self -> Int }
let A: [n@Int] { @S { impl let go@Self -> Int: { self | $n } } }
var s@S: 1 ~ A
(s, A) ~ is ~ if { let a@A: s; a$n ~ outln }
