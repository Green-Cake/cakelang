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

### Java の null

Java のメソッドが `null` を返すと、Cake では `unit` になります。

```cake
let m: unit ~ java.util.HashMap<>
("a", 1) ~ m$put
("zzz" ~ m$get) = unit ~ outln
// => true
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
| まとめる | `$sum` `$mean` `$fold` `$reduce` `$join` `$groupBy` `$countBy` |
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

## Map

キーと値の表は、Java の `Map` をそのまま使います。`キー & 値` は 1 組だけの `Map`、`dict` はキーと値を交互に並べた列から `Map` を作ります。値は `#` で取り出します。

```java
import java.util.*;

void main() {
    var prices = Map.of("tea", 300, "cake", 500);
    System.out.println(prices.get("cake"));   // => 500
}
```

```cake
let prices: #("tea", 300, "cake", 500) ~ dict
prices#"cake" ~ outln
// => 500
"tea" & 300 ~ outln
// => {tea=300}
```

ないキーを `#` で取り出すとエラーになります。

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
