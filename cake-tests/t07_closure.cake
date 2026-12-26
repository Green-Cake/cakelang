let counter: { start |
    var c: start
    { c: c + 1; c }
}
let k: 10 ~ counter
unit ~ k ~ outln
unit ~ k ~ outln
var total: 0
let addTo: { x | total: total + x }
(1, 10) ~ irange ~ for { i | i ~ addTo }
total ~ outln
