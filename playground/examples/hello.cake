// Cake へようこそ。「実行」か Ctrl + Enter で動きます。
"Hello, Cake!" ~ outln

// 値を ~ で関数に渡します。f(x) ではなく x ~ f です。
let twice@Int -> Int: { n | n * 2 }
let inc@Int -> Int: { n | n + 1 }
5 ~ twice ~ inc ~ outln

// if や for も関数です。
1..15 ~ for { i |
    let fizz: i % 3 = 0
    let buzz: i % 5 = 0
    fizz && buzz ~ if { "FizzBuzz" } {
        fizz ~ if { "Fizz" } { buzz ~ if { "Buzz" } { i ~ str } }
    } ~ outln
}
