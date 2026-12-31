// null はありません。値がないかもしれないことは、型 T? で表します。
let Person: [name@String, age@Int]
let people: #(("Ann", 30) ~ Person, ("Bob", 25) ~ Person)

let find@String -> Person?: { name | people$find { p | p$name = name } }

// match で、あるときと、ないときに分けます。
let greet@String -> String: { name |
    name ~ find ~ match {
        Maybe.Value[p] => p$name + " は " + p$age + " 歳"
        Maybe.Null     => name + " は見つかりません"
    }
}
"Ann" ~ greet ~ outln
"Eve" ~ greet ~ outln

// ? は、ないときの代わりの値を決めます。
(("12" ~ tryInt) ? 0) ~ outln
(("abc" ~ tryInt) ? 0) ~ outln
