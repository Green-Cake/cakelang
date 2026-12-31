// レコード: フィールドと、self を最後に受け取るメソッド
let Item: [name@String, price@Int] {
    let discounted: { percent, self | $price - $price * percent / 100 }
}

let tea: ("tea", 300) ~ Item
tea ~ outln
tea$name ~ outln
10 ~ tea$discounted ~ outln

// フィールドは変えられません。一部だけ変えたコピーを作ります。
let greenTea: tea ~ [name: "green tea"]
greenTea ~ outln

// = は中身を比べます。
tea = (("tea", 300) ~ Item) ~ outln

// 継承。親のコンストラクタに渡す値を [ ] に書きます。
let SaleItem: [name@String, price@Int, off@Int] <- Item[name, price] {
    let label: { self | $name + ": " + ($off ~ self$discounted) }
}
(("cake", 500, 20) ~ SaleItem)$label ~ outln
