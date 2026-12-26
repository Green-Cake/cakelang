let xs: (1, 2) ~ seq
let f: { a@Int, b@Int | a > b }
(f ~ xs$filter) ~ outln
