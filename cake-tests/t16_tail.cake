let loopDown: { n, acc |
    (n = 0) ~ if { acc } { ((n - 1), (acc + 1)) ~ loopDown }
}
(100000, 0) ~ loopDown ~ outln
