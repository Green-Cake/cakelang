// { … } ~ try は、中で起きた例外を受け止めて Result にします。
{ 12 / 4 } ~ try ~ outln
{ 12 / 0 } ~ try ~ outln

// 戻り値の型を Result<T> と書くと、中の例外は自動で Error になります。
let ratio@Int -> Int -> Result<Int>: { a, b | a / b }

// ? は、失敗したときの代わりの値を決めます。
((12, 0) ~ ratio ? -1) ~ outln

// match で、成功と失敗に分けます。
let show@Result<Int> -> String: match {
    Value[v] => "値は " + v
    Error[e] => "失敗: " + e$getMessage
}
(12, 5) ~ ratio ~ show ~ outln
(12, 0) ~ ratio ~ show ~ outln

// throws の付いた Java のメソッドも、Result を返します。
"42" ~ java.lang.Integer.parseInt ~ show ~ outln
"四十二" ~ java.lang.Integer.parseInt ~ show ~ outln
