# 5. T? と Seq

前: [レコード](04-records.md) ・ [目次](../../README.md#文法ガイド) ・ 次: [enum と match](06-enum-and-match.md)

## T? … 値がないかもしれない型

Cake に `null` リテラルはありません。値がないかもしれないことは、型に `?` を付けて表します。`T?` は `Maybe<T>` の省略で、中身は次のどちらかです。

- `Maybe.Value[value]` … 値がある
- `Maybe.Null` … 値がない

| Java | Cake |
|---|---|
| `Optional<Integer>` | `Int?` |
| `Optional.of(3)` | `3 ~ Maybe.Value`、または `3` |
| `Optional.empty()` | `Maybe.Null` |
| `o.orElse(0)` | `o ? 0` |
| `o.isPresent()` で分ける | `match` |

```java
import java.util.*;

static Optional<Integer> find(String key) {
    return key.equals("a") ? Optional.of(1) : Optional.empty();
}

void main() {
    System.out.println(find("a").orElse(0) + 10);   // => 11
    System.out.println(find("b").orElse(0) + 10);   // => 10
}
```

```cake
let find@String -> Int?: { key |
    key = "a" ~ if { 1 } { Maybe.Null }      // 1 は自動で Maybe.Value に包まれる
}

("a" ~ find ? 0) + 10 ~ outln
// => 11
("b" ~ find ? 0) + 10 ~ outln
// => 10
```

### 包むのは自動、外すのは自分で

`T?` の場所に `T` の値を渡すと、自動で包みます。反対に、`T?` を `T` として使うことはできません。

```cake-error
let xs: #(3, 1, 2)
xs$max + 1 ~ outln
// 型エラー: + に使えない型です: Maybe<Int> と Int
```

外し方は 3 つあります。

```cake
let v@Int?: 5

// 1. ? で、ないときの値を決める。右側は、必要なときだけ計算される
(v ? 0) + 1 ~ outln
// => 6

// 2. match で分ける
v ~ match {
    Value[n] => "値は " + n
    Null => "なし"
} ~ outln
// => 値は 5

// 3. あるはずのときは、let で受け取る（なければエラーで止まる）
let Maybe.Value[n]: v
n + 1 ~ outln
// => 6
```

`?` は続けて書けます。`a ? b ? c` は、最初に見つかった値になります。

### T? を返す関数

標準の関数は、失敗しうるときに例外を投げず、`T?` を返します。

| 関数 | 値がないのは |
|---|---|
| `"12" ~ tryInt`、`"1.5" ~ tryDouble` | 数として読めないとき |
| `xs$first`、`xs$last`、`xs$min`、`xs$max`、`xs$mean`、`f ~ xs$reduce` | 空のとき |
| `i ~ xs$get` | 範囲の外のとき |
| `f ~ xs$find` | 見つからないとき |
| else のない `if` | 条件が偽のとき |

### 共通のメンバー

`T?` と、次の `Result<T>` には、同じメンバーがあります。

| メンバー | 働き |
|---|---|
| `$get` | 値を取り出す。なければエラーで止まる |
| `$unwrap` | `T?` にする |
| `f ~ v$map` | 値があれば `f` を適用する |

```cake
let v@Int?: 5
v$get + 1 ~ outln
// => 6
{ n | n * 2 } ~ v$map ~ outln
// => Maybe.Value(value=10)
```

### Java の null

Java のメソッドが `null` を返すと、Cake では `unit` になります。

```cake
let m: unit ~ java.util.HashMap<>
("a", 1) ~ m$put
("zzz" ~ m$get) = unit ~ outln
// => true
```

## Result … 失敗するかもしれない値

`Result<T>` は、成功した値か、起きた例外のどちらかです。Java の `try` / `catch` の代わりに使います。

- `Result.Value[value]` … 成功した
- `Result.Error[error]` … 失敗した。`error` は、受け止めた例外

受け止め方は 2 つあります。

```java
static int parse(String s) {
    try {
        return Integer.parseInt(s);
    } catch (NumberFormatException e) {
        return 0;
    }
}

void main() {
    System.out.println(parse("abc"));   // => 0
}
```

```cake
// 1. { … } ~ try で、ブロックの中の例外を受け止める
{ 12 / 4 } ~ try ~ outln
// => Result.Value(value=3)
{ 12 / 0 } ~ try ~ outln
// => Result.Error(error=java.lang.ArithmeticException: / by zero)

// 2. 戻り値の型を Result<T> と書いた関数は、中の例外を自動で受け止める
let ratio@Int -> Int -> Result<Int>: { a, b |
    b < 0 ~ if { panic { "負の数です" } }
    a / b                                  // 値は自動で Result.Value に包まれる
}
((12, 0) ~ ratio ? 0) ~ outln
// => 0
(12, 0) ~ ratio ~ match {
    Value[v] => "値は " + v
    Error[e] => "失敗: " + e$getMessage
} ~ outln
// => 失敗: / by zero
```

- `?`、`match`、`$get`、`$unwrap`、`$map` は、`T?` と同じように使えます。`$map` の関数の中で起きた例外も `Error` になります。
- 例外、`0` での割り算などの実行時のエラー、`panic` を受け止めます。`return` と、スタックあふれなどの Java の `Error` は受け止めません。
- `$map` や `$filter` の列は、使うときに計算されます。`{ xs$map { … } } ~ try` の中では、まだ何も計算されていません。例外を受け止めるには `~ collect` を付けます。
- 失敗した `Result` を使わずに捨てると、実行時に警告が出ます。無視してよいときは `? unit` を付けてください。

`throws` の付いた Java のメソッドとコンストラクタも `Result` を返します。

```cake
"41" ~ java.lang.Integer.parseInt ~ outln
// => Result.Value(value=41)
("x" ~ java.lang.Integer.parseInt ? 0) + 1 ~ outln
// => 1
```

`Result` のまま計算に使うことはできません。

```cake-error
("41" ~ java.lang.Integer.parseInt) + 1 ~ outln
// 型エラー: + に使えない型です: Result<Int> と Int
```

### 自分の型でも使う … Box

「自動で包む」と「`?` で取り出す」は、組み込みの trait `Box<T>` の働きです。実装すれば、自分の型でも同じことができます。

```cake
let Loading<T!>: enum {
    Done[value@T!]
    Waiting
    @Box<T!> {
        impl let wrap: { v | v ~ Self.Done }
        impl let unwrap@Self -> T!?: match { Done[v] => v; Waiting => Maybe.Null }
    }
}
let x@Loading<Int>: 5                      // 自動で Done[5]
(x ? 0) + (Loading.Waiting ? 1) ~ outln
// => 6

// T? でも Result でも Loading でも受け取れる関数
let orZero@Box<Int> -> Int: { b | b ? 0 }
({ 1 / 0 } ~ try ~ orZero, 3 ~ Maybe.Value ~ orZero, x ~ orZero) ~ seq ~ outln
// => [0, 3, 5]
```

## Seq … 変えられない列

`#( … )` で作ります。型は `Seq<Int>` のように、要素の型を付けて書きます。

```java
import java.util.*;

void main() {
    List<Integer> xs = List.of(10, 20, 30);
    System.out.println(xs.get(1));    // => 20
    System.out.println(xs.size());    // => 3
    var more = new ArrayList<>(xs);   // 足すには、写してから
    more.add(40);
    System.out.println(more);         // => [10, 20, 30, 40]
}
```

```cake
let xs: #(10, 20, 30)          // Seq<Int>
xs#1 ~ outln                   // 0 から数える。範囲の外ならエラー
// => 20
xs$size ~ outln
// => 3
xs + 40 ~ outln                // 足した新しい列。xs は変わらない
// => [10, 20, 30, 40]
0 + xs ~ outln
// => [0, 10, 20, 30]
```

- 列どうしの `=` は、[中身を比べます](01-basics.md#-は中身を比べる)。終わりのない列どうしが同じ中身だと、比べ終わりません。
- 列どうしをつなぐのは `$concat` です。`xs + ys` では、`ys` が 1 つの要素として足されます。
- 要素の型が違うものを足すと、型エラーになります。混ぜたいときは `let xs@Seq: …` のように、要素の型を書かずに宣言します。
- `(1, 2) ~ seq` でも列を作れます。Java のコレクションを 1 つ渡すと、中身を並べた列になります。空の列は `#()` か `seq` です。

### Seq の関数

Java の `Stream` にあたる操作を、列から直接呼びます。

```java
import java.util.*;

void main() {
    var words = List.of("apple", "fig", "kiwi");
    System.out.println(words.stream()
        .filter(w -> w.length() > 3)
        .map(String::toUpperCase)
        .toList());                                              // => [APPLE, KIWI]
    System.out.println(words.stream().mapToInt(String::length).sum());   // => 12
}
```

```cake
let words: #("apple", "fig", "kiwi")

words ~ filter { w | w$length > 3 } ~ map { w | w$toUpperCase } ~ outln
// => [APPLE, KIWI]
(words$map { w | w$length })$sum ~ outln
// => 12
```

関数の渡し方は 2 通りあります。

- `xs$map { x | … }` … 1 つだけ使うとき
- `xs ~ map { x | … } ~ filter { x | … }` … 続けて使うとき。`{ … }` のすぐ後ろに `$` は書けないので、`$` でつなぐなら `( )` で囲む

| 目的 | 関数 |
|---|---|
| 変える | `$map` `$mapIndexed` `$flatMap` `$zip` `$chunked` |
| 選ぶ | `$filter` `$distinct` `$take` `$takeLast` `$drop` `$dropLast` |
| 足す、変えた写し | `$append` `$prepend` `$concat` `$set` `$removeAt` |
| 並べる | `$sort` `$sortDesc` `$sortBy` `$sortByDesc` `$reverse` |
| 調べる | `$size` `$isEmpty` `$contains` `$indexOf` `$any` `$all` `$count` |
| 取り出す（`T?`） | `$first` `$last` `$get` `$find` `$min` `$max` |
| まとめる | `$sum` `$mean` `$fold` `$reduce` `$join` `$groupBy` `$countBy`（[`Dict`](#dict-と-set) になる） |
| 順に使う | `$each` |

引数が 2 つあるものは、`( )` で渡します。

```cake
let xs: #(3, 1, 2)
(0, { acc, x | acc + x }) ~ xs$fold ~ outln
// => 6
(1, 9) ~ xs$set ~ outln            // 1 番目を 9 にした写し
// => [3, 9, 2]
", " ~ xs$join ~ outln
// => 3, 1, 2
```

### 遅延評価

`map` や `filter` は、結果が必要になるまで計算しません。Java の `Stream` と似ていますが、2 つ違いがあります。

- 何度でも使えます。`Stream` は 1 回使うと閉じます。
- 結果を覚えないので、使うたびに計算し直します。固定したいときは `~ collect` を付けます。

```cake
let say: { x@Int | "計算 " + x ~ outln; x * 10 }
let ys: #(1, 2)$map { x | x ~ say }     // まだ計算しない

ys$sum ~ outln
// => 計算 1
// => 計算 2
// => 30

let zs: ys ~ collect                     // ここで計算して、覚える
// => 計算 1
// => 計算 2
zs$sum ~ outln
// => 30
```

### 範囲

`1..5` や `0..<n` も、列と同じ関数を使えます。

```cake
(1..4)$map { i | i * i } ~ outln
// => [1, 4, 9, 16]
(1..100)$sum ~ outln
// => 5050
```

### 1 つずつ足して作る

くり返しながら列を作るときは、`Builder` を使います。Java の `ArrayList` に足してから `List.copyOf` するのと同じ形です。

```cake
let b: unit ~ Builder
1..3 ~ for { i | i * i ~ b$add }
b$build ~ outln
// => [1, 4, 9]
```

## Dict と Set

キーと値の表は `Dict`、重なりのない集まりは `Set` です。どちらも変更できない値で、足したり消したりすると新しいものができます。Java の `Map` に当たりますが、`map` は列の変換と紛らわしいので、Cake では `Dict` と呼びます。

```java
import java.util.*;

void main() {
    var prices = new LinkedHashMap<String, Integer>();
    prices.put("tea", 300);
    prices.put("cake", 500);
    System.out.println(prices.get("cake"));               // => 500
    System.out.println(prices.getOrDefault("milk", 0));   // => 0
}
```

```cake
let prices: #("tea": 300, "cake": 500)
prices#"cake" ~ outln                    // なければエラー
// => 500
("milk" ~ prices$get) ? 0 ~ outln        // $get は T? を返す
// => 0
let more: ("milk", 200) ~ prices$put     // 足した新しい Dict
more ~ outln
// => [tea: 300, cake: 500, milk: 200]
prices$size ~ outln
// => 2
```

| 目的 | `Dict` のメンバー |
|---|---|
| 作る | `#(キー: 値, …)`、`unit ~ Dict.empty`、`(キーの列, 値の列) ~ Dict.zip`、`javaMap ~ Dict.of` |
| 取り出す | `d#key` `$get` `$has` `$size` `$isEmpty` `$keys` `$values` `$entries` |
| 変えた写し | `$put` `$remove` `$update` `$merge`（`a + b` も同じ） `$filter` `$mapValues` |
| 順に使う | `$each { k, v \| … }` `$map { k, v \| … }`（結果は列） `$any` `$all` |

- 並びは、入れた順です。`=` は、並びを比べません。
- キーには、`=` と `@Hash` の決まる値なら何でも使えます。レコードや列でもかまいません。
- `$update` は、今の値から次の値を作ります。`(key, 0, { n | n + 1 }) ~ d$update` は、数えるときに使えます。

`$groupBy` と `$countBy` は `Dict` を返します。

```cake
let words: #("tea", "cake", "pie")
let byLength: words$groupBy { w | w$length }
byLength#3 ~ outln
// => [tea, pie]
byLength$each { n, ws | (n + "文字: " + ws$size) ~ outln }
// => 3文字: 2
// => 4文字: 1
words$countBy { w | w$length } ~ outln
// => [3: 2, 4: 1]
```

`Set` は、列から `~ Set.of` で作ります。`+` は合わせたもの、`-` は除いたものです。`Seq` の関数もそのまま使えます。

```cake
let a: #(1, 2, 3, 2) ~ Set.of
let b: #(3, 4) ~ Set.of
a ~ outln
// => {1, 2, 3}
(2 ~ a$has) ~ outln
// => true
a + b ~ outln
// => {1, 2, 3, 4}
(b ~ a$intersect, a - b) ~ seq ~ outln
// => [{3}, {1, 2}]
```

## 自分の型を Seq にする

`@Seq` で `iterator` を実装すると、`$map` などがすべて使えるようになります。Java の `Iterable` の実装にあたります。`iterator` は、呼ぶたびに次の値を返し、終わったら `Maybe.Null` を返す関数を返します。

```cake
let CountDown: [from@Int] {
    @Seq<Int> {
        impl let iterator: { self |
            var n: $from
            { n > 0 ~ if { n: n - 1; (n + 1) ~ Maybe.Value } { Maybe.Null } }
        }
    }
}
let c: 3 ~ CountDown
c$map { x | x * 10 } ~ outln
// => [30, 20, 10]
c$sum ~ outln
// => 6
```
