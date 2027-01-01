# 12. 文字列、JSON、通信、ファイル、日時

標準ライブラリのうち、`text`、`json`、`http` の使い方です。どれも ``use `名前` `` で読み込みます。

前: [文法の一覧](11-syntax.md) ・ [目次](../../README.md#文法ガイド)

## text — 文字列

文字列のメンバーが増えます。幅は、全角の文字を 2 と数えます。

```cake
use `text`

" red  green blue "$words ~ outln
// => [red, green, blue]
("=" ~ "name=Ann"$before, "=" ~ "name=Ann"$after) ~ seq ~ outln
// => [name, Ann]
(8 ~ "りんご"$fit) + "|" ~ outln
// => りんご  |
(1234567.891, 2) ~ Text.fixed ~ outln
// => 1,234,567.89
#(#("品名", "値段"), #("りんご", 120), #("tea", 3000)) ~ Text.table ~ outln
// => 品名    値段
// => りんご   120
// => tea     3000
```

| 目的 | メンバー |
|---|---|
| 分ける | `$words` `$rows` `$before` `$after` `$dropPrefix` `$dropSuffix` |
| 変える | `$capitalize` `$reversed` `$shorten` |
| 幅 | `$width` `$fit`（左に寄せる） `$fitRight` `$fitCenter` |
| 数と表 | `Text.fixed` `Text.plain` `Text.percent` `Text.table` |

### 正規表現

書き方は Java と同じです。

```java
import java.util.regex.*;

void main() {
    var m = Pattern.compile("([a-z]+)=([0-9]+)").matcher("a=1, b=22");
    while (m.find()) System.out.println(m.group(1) + ":" + m.group(2));
    // => a:1
    // => b:22
}
```

```cake
use `text`

let pair: "([a-z]+)=([0-9]+)" ~ Regex.of
"a=1, b=22" ~ pair$findAll ~ for { m | ((1 ~ m$group) + ":" + (2 ~ m$group)) ~ outln }
// => a:1
// => b:22
("a=1" ~ pair$matches, "?" ~ pair$test) ~ seq ~ outln
// => [true, false]
("#", "a1b22") ~ ("[0-9]+" ~ Regex.of)$replace ~ outln
// => a#b#
```

## json — JSON

Java の標準ライブラリに JSON はありません。Cake では、レコードの型を渡すだけで読めます。

```cake
use `json`

let Item: [name@String, price@Int]
let Order: [id@Int, note@String?, items@Seq<Item>]

let text: "{\"id\": 7, \"items\": [{\"name\": \"tea\", \"price\": 300}]}"
let order: ((text, Order) ~ Json.read)$get
order$items$map { i | i$price } ~ outln
// => [300]
order ~ Json.write ~ outln
// => {"id":7,"note":null,"items":[{"name":"tea","price":300}]}
```

結果は `Result` です。合わないところは、場所が分かります。

```cake
use `json`

let Item: [name@String, price@Int]
("[{\"name\": \"tea\", \"price\": \"高い\"}]", Item) ~ Json.readAll ~ match {
    Value[xs] => xs ~ str
    Error[e]  => e$getMessage
} ~ outln
// => $[0].price: Int に入る整数が必要ですが、文字列です
```

| Cake の型 | JSON |
|---|---|
| レコード | オブジェクト。`T?` のフィールドは、`null` でも、なくてもよい |
| `Dict<String, T>` | オブジェクト |
| `Seq<T>`、`Set<T>` | 配列（いちばん外側が配列なら `Json.readAll`） |
| フィールドのないバリアント | 名前の文字列 |
| フィールドのあるバリアント | `{"type": "名前", フィールド…}` |

形が決まっていない JSON は、enum の `Json` として読み、`match` で分けられます。

```cake
use `json`

let j: ("{\"user\": {\"name\": \"Ann\"}, \"tags\": [1, 2]}" ~ Json.parse)$get
("name" ~ ("user" ~ j$at)$at) ~ match { Json.Str[s] => s; _ => "?" } ~ outln
// => Ann
(("tags.1" ~ j$path)$int ? 0) + 1 ~ outln
// => 3
#("ok": true, "list": #(1, 2)) ~ Json.pretty ~ outln
// => {
// =>   "ok": true,
// =>   "list": [
// =>     1,
// =>     2
// =>   ]
// => }
```

## http — 通信

結果は `Result` です。つながらないときや、時間切れのときは `Error` になります。404 や 500 は返事が来ているので `Value` で、`$ok` が `false` になります。

```
use `http`

let User: [name@String, age@Int]

"https://example.com/users/1" ~ Http.get ~ match {
    Value[r] => r$ok ~ if { ((User ~ r$read)$get)$name } { "エラー " + r$status }
    Error[e] => "つながらない"
} ~ outln

("https://example.com/users", ("Bob", 5) ~ User) ~ Http.postJson
```

細かく決めるときは、`Http.request` で作って `Http.send` で送ります。

```
let q: ("Accept", "text/plain") ~ (("PUT", url) ~ Http.request)$header
3.0 ~ ("本文" ~ q$body)$timeout ~ Http.send
```

通信はブラウザーの Playground では使えません。

## file — ファイルとフォルダー

場所を `Path` で表し、`/` でつなぎます。失敗するかもしれない操作は `Result` を返します。

```
use `file`

let dir: "data" ~ Path
let memo: dir / "memo.txt"

dir$makeDirs$get
("こんにちは" ~ memo$write)$get
memo$read ? "" ~ outln                       // こんにちは
memo$readLines ~ match {
    Value[ls] => ls$size + " 行"
    Error[e]  => "読めない"
} ~ outln                                    // 1 行
dir$list$get$map { f | f$name } ~ outln      // [memo.txt]
```

| 種類 | メンバー |
|---|---|
| 場所 | `$name`、`$stem`（拡張子なしの名前）、`$ext`、`$parent`（`Path?`）、`$absolute`、`"png" ~ p$withExt` |
| 調べる | `$exists`、`$isFile`、`$isDir`、`$size`、`$modified`（`DateTime`） |
| 読み書き | `$read`、`$readLines`、`s ~ p$write`（上書き）、`s ~ p$append`、`lines ~ p$writeLines` |
| フォルダー | `$list`（すぐ中のもの）、`$walk`（奥のものも含む、すべてのファイル）、`$makeDirs` |
| 動かす、消す | `to ~ p$copyTo`、`to ~ p$moveTo`（行き先があれば `Error`）、`$delete`、`$deleteAll`（中身もすべて） |

`$exists` から `$isDir` までの3つのほかは、`$size` から下がすべて `Result` です。`unit ~ Path.current`、`unit ~ Path.home`、`unit ~ Path.makeTemp`（一時フォルダーを作る。`Result`）もあります。文字は UTF-8 で読み書きします。

## time — 日付と時刻

```cake
use `time`

let d: (2027, 1, 31) ~ Date
d + (3 ~ Period.days) ~ outln
// => 2027-02-03
d + (1 ~ Period.months) ~ outln
// => 2027-02-28
(((2027, 12, 25) ~ Date) - d)$dayCount ~ outln
// => 328
d < ((2027, 2, 1) ~ Date) ~ outln
// => true
"M月d日" ~ d$format ~ outln
// => 1月31日

let t: (9, 30) ~ d$at
t + (90 ~ Duration.minutes) ~ outln
// => 2027-01-31T11:00
(2 ~ Duration.hours) + (30 ~ Duration.minutes) ~ outln
// => 2:30:00

("2027-02-30" ~ Date.parse) ~ match { Value[x] => x ~ str; Error[_] => "ない日付" } ~ outln
// => ない日付
```

| 型 | 表すもの | 作り方 |
|---|---|---|
| `Date` | 日付 | `(2027, 1, 31) ~ Date`、`unit ~ Date.today`、`Date.parse`、`Date.parseAs` |
| `DateTime` | 日付と時刻 | `(9, 30) ~ d$at`、`unit ~ DateTime.now`、`DateTime.parse`、`DateTime.parseAs` |
| `Period` | 暦の上の間（月と日） | `Period.days`、`weeks`、`months`、`years` |
| `Duration` | 時計で計る長さ | `Duration.seconds`、`millis`、`minutes`、`hours`、`{ … } ~ Duration.measure` |

- `Date` には `Period` を、`DateTime` には `Period` と `Duration` を、足したり引いたりできます。
- `Date` どうしの差は `Period`（日だけ）、`DateTime` どうしの差は `Duration` です。
- 曜日は `$weekday`（enum の `Weekday`）、満ちた月の数は `to ~ d$monthsUntil`、間の日付の列は `to ~ d$until` です。
- `(2027, 2, 30) ~ Date` のような、ない日付は、計算や表示に使ったときにエラーになります。先に調べるときは `Date.of` を使います（`Result`）。
- 時差は扱いません。時差のいる計算には、`java.time` を直接使ってください。
