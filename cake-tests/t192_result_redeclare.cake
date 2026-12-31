// Result と try は、自分で宣言し直してよい
let Result: [a@Int, b@String]
let try: { x | x + 1 }
(1, "a") ~ Result ~ outln
3 ~ try ~ outln
let f@Int -> Result: { n | (n, "b") ~ Result }
4 ~ f ~ outln
