// #( ) は、変えられない列（Seq）です。
let xs: #(5, 3, 8, 1)
xs$sort ~ outln
xs + 10 ~ outln
xs#0 ~ outln

// 値を順に変えていきます。
xs ~ filter { x | x > 2 } ~ map { x | x * x } ~ outln
xs$sum ~ outln
(1, { a, b | a * b }) ~ xs$fold ~ outln

// 分解。_ で始まる名前が、残りを受け取ります。
let (first, _middle, last): xs
first + last ~ outln
middle ~ outln

// 素数を並べる
let isPrime@Int -> Bool: { n | n >= 2 && ((2..<n) ~ filter { d | n % d = 0 })$isEmpty }
1..50 ~ filter { n | n ~ isPrime } ~ collect ~ outln
