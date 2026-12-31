// JSON を、レコードの型に合わせて読みます。
use `json`

let Item: [name@String, price@Int]
let Order: [id@Int, note@String?, items@Seq<Item>]

let text: "{\"id\": 7, \"items\": [{\"name\": \"tea\", \"price\": 300}, {\"name\": \"cake\", \"price\": 500}]}"
let order: ((text, Order) ~ Json.read)$get
("合計 " + (order$items$map { i | i$price })$sum) ~ outln

// 値は、そのまま JSON にできます。
order ~ Json.pretty ~ outln

// 合わないところは、場所が分かります。
("{\"id\": 1, \"items\": [{\"name\": \"tea\"}]}", Order) ~ Json.read ~ match {
    Value[o] => "読めた"
    Error[e] => e$getMessage
} ~ outln
