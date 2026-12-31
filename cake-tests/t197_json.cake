// json.cake: 読み書きと、型に合わせた変換
use `json`
let j: "{\"name\": \"Ann\", \"tags\": [1, 2.5, true, null], \"o\": {}}" ~ Json.parse
j ~ outln
("name" ~ j$get$at) ~ match { Json.Str[s] => s; _ => "?" } ~ outln
("tags.1" ~ j$get$path) ~ outln
j$get ~ Json.pretty ~ outln
let Color: enum { Red; Blue }
let Shape: enum { Circle[r@Double]; Rect[w@Double, h@Double]; Dot }
let Item: [name@String, price@Int]
let Person: [name@String, age@Int, email@String?, items@Seq<Item>, color@Color, shape@Shape, scores@Dict<String, Int>, tags@Set<Int>]
let p: ("Ann \"A\"\n", 30, Maybe.Null, #(("tea", 300) ~ Item), Color.Blue, 1.5 ~ Shape.Circle, #("a": 1), #(1, 2) ~ Set.of) ~ Person
let text: p ~ Json.write
text ~ outln
let q: (text, Person) ~ Json.read
q ~ outln
q$get = p ~ outln
q$get$items$map { i | i$price + 1 } ~ outln
let bad: { t, ty | ((t, ty) ~ Json.read) ~ match { Value[v] => "ok " + v; Error[e] => e$getMessage } ~ outln }
("{\"name\":\"a\",\"price\":\"b\"}", Item) ~ bad
("{\"name\":\"a\"}", Item) ~ bad
("{\"name\":\"a\",}", Item) ~ bad
("[1,\n 2", Item) ~ bad
("\"Green\"", Color) ~ bad
("3000000000", Int) ~ bad
("[{\"name\":\"a\",\"price\":1},{\"name\":\"a\",\"price\":1.5}]", Item) ~ Json.readAll ~ outln
#(1, "a", true, 2.5) ~ Json.write ~ outln
#("name": "Ann", "n": 1) ~ Json.write ~ outln
"\"\\u3042\\n\\t\"" ~ Json.parse ~ outln
"1 2" ~ Json.parse ~ outln
// 型引数のあるレコード、入れ子の enum、数の大きさ、Dyn
let Box2: [v@T!, more@Seq<T!>]
let Uses: [b@Box2<Int>, any@Dyn, big@Long, by@Dict<String, Item>]
let us: ("{\"b\":{\"v\":1,\"more\":[2]},\"any\":[1,{\"k\":null}],\"big\":3000000000,\"by\":{\"x\":{\"name\":\"n\",\"price\":1,\"extra\":0}}}", Uses) ~ Json.read
us ~ outln
("{\"b\":{\"v\":\"s\",\"more\":[]},\"any\":0,\"big\":1,\"by\":{}}", Uses) ~ bad
((("{\"name\":\"a\",\"price\":1}" ~ Json.parse)$get, Item) ~ Json.to ~ { r | r$get })$price + 1 ~ outln
let w@Json: #("n": 12345678901234567890.0, "s": "\t\"/") ~ Json.of
w ~ outln
(0.0 / 0.0) ~ { x | { x ~ Json.write } ~ try } ~ match { Value[_] => "書けた"; Error[e] => e$getMessage } ~ outln
