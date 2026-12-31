// else の側と、if の後では絞り込まない
let S: trait { let go@Self -> Int }
let A: [n@Int] { @S { impl let go@Self -> Int: { self | $n } } }
let f: { s@S | (s, A) ~ is ~ if { 0 } { let a@A: s; a$n } }
(1 ~ A) ~ f ~ outln
