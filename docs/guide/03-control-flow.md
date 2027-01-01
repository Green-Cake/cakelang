# 3. 制御の流れ

前: [関数](02-functions.md) ・ [目次](../../README.md#文法ガイド) ・ 次: [レコード](04-records.md)

Java の `if`、`for`、`while` は構文ですが、Cake では[ブロックを受け取る関数](02-functions.md#ブロックを渡す)です。

| Java | Cake |
|---|---|
| `if (c) { A } else { B }` | `c ~ if { A } { B }` |
| `c ? a : b` | `c ~ if { a } { b }` |
| `if … else if … else` | `c1 ~ if { A } ? c2 ~ if { B } ? C` |
| `switch` | [`match`](06-enum-and-match.md) |
| `for (int i = 1; i <= 3; i++)` | `1..3 ~ for { i \| … }` |
| `for (var x : xs)` | `xs ~ for { x \| … }` |
| `while (c) { … }` | `loop { …; c }` |
| `continue` | `return`（ブロックに引数を書いたとき） |
| `break` | なし（下の「ループの途中で抜ける」） |
| `throw new RuntimeException("…")` | `panic { "…" }` |
| `try` / `catch` | [`{ … } ~ try`](05-maybe-and-seq.md#result--失敗するかもしれない値) |

## if

値を返すので、三項演算子と `if` 文の両方の代わりになります。

```java
static String level(int n) {
    return n > 10 ? "大" : "小";
}

void main() {
    System.out.println(level(20));   // => 大
    if (level(3).equals("小")) {
        System.out.println("小さい");  // => 小さい
    }
}
```

```cake
let level@Int -> String: { n | n > 10 ~ if { "大" } { "小" } }
20 ~ level ~ outln
// => 大

(3 ~ level) = "小" ~ if { "小さい" ~ outln }
// => 小さい
```

else のブロックを書かないと、結果は [`T?`](05-maybe-and-seq.md) になります。条件が偽なら `Maybe.Null` です。

```cake
let half@Int -> Int?: { n | n % 2 = 0 ~ if { n / 2 } }
4 ~ half ~ outln
// => Maybe.Value(value=2)
5 ~ half ~ outln
// => Maybe.Null
```

### else if

`?` は「左に値がなければ右」という演算子です。else のない `if` を `?` でつなぐと、`else if` の並びになります。

```java
static String grade(int s) {
    if (s >= 80) return "A";
    else if (s >= 60) return "B";
    else return "C";
}

void main() {
    System.out.println(grade(90) + grade(70) + grade(10));   // => ABC
}
```

```cake
let grade@Int -> String: { s |
    s >= 80 ~ if { "A" } ?
    s >= 60 ~ if { "B" } ?
    "C"
}
#(90, 70, 10)$map { s | s ~ grade } ~ outln
// => [A, B, C]
```

## for と範囲

`for` は、`Seq`、範囲、文字列、Java のコレクションや配列を、先頭から順にブロックへ渡します。

```java
void main() {
    for (int i = 1; i <= 3; i++) System.out.print(i);
    for (int i = 0; i < 3; i++) System.out.print(i);
    for (var s : java.util.List.of("a", "b")) System.out.print(s);
    System.out.println();   // => 123012ab
}
```

```cake
1..3 ~ for { i | i ~ out }          // 3 を含む
0..<3 ~ for { i | i ~ out }         // 3 を含まない
#("a", "b") ~ for { s | s ~ out }
unit ~ outln
// => 123012ab
```

番号も使うときは `forIndexed`、決まった回数だけくり返すときは `repeat` です。

```cake
#("x", "y") ~ forIndexed { w | w$i + ":" + w$v ~ outln }
// => 0:x
// => 1:y

2 ~ repeat { i | i + " 回目" ~ outln }     // 0 から数える
// => 0 回目
// => 1 回目
```

ただし、列から別の列や値を作るときは、`for` ではなく [`$map` や `$filter`](05-maybe-and-seq.md#seq-の関数) を使うほうが短く書けます。

## loop

`while` の代わりです。ブロックの最後の値が `true` の間、くり返します。本体を先に実行するので、Java の `do … while` と同じ動きです。

```java
void main() {
    int n = 1;
    do {
        n = n * 2;
    } while (n < 100);
    System.out.println(n);   // => 128
}
```

```cake
var n: 1
loop {
    n: n * 2
    n < 100
}
n ~ outln
// => 128
```

## ループの途中で抜ける

`return` は、[引数を書いた、いちばん内側の関数](02-functions.md#return)から戻ります。そのため、`for` のブロックに引数を書くかどうかで、動きが変わります。

**引数を書いたブロックの `return` は、Java の `continue` にあたります。** その回だけを終えて、次へ進みます。

```cake
1..4 ~ for { i |
    i = 2 ~ if { return }
    i ~ out
}
unit ~ outln
// => 134
```

**引数を書かず `it` を使うブロックの `return` は、外側の関数から戻ります。** Java のループの中の `return` と同じです。`for` のように[その場で実行する関数](02-functions.md#return)に渡すブロックでだけ書けます。

```java
static String square(int n) {
    for (int i = 1; i <= 10; i++) {
        if (i * i == n) return "平方数";
    }
    return "ほか";
}

void main() {
    System.out.println(square(9));   // => 平方数
}
```

```cake
let square@Int -> String: { n |
    1..10 ~ for { it * it = n ~ if { return "平方数" } }
    "ほか"
}
9 ~ square ~ outln
// => 平方数
8 ~ square ~ outln
// => ほか
```

`break` にあたるものはありません。探すだけなら、見つかったところで止まる `$find`、`$any`、`$all` が使えます。

```cake
(1..10)$any { i | i * i = 9 } ~ outln
// => true
((1..10)$find { i | i * i > 30 } ? 0) ~ outln
// => 6
```

## エラー

`panic` は、プログラムをエラーで止めます。

```java
static int positive(int n) {
    if (n < 0) throw new IllegalArgumentException("負の数です: " + n);
    return n;
}
```

```cake-error
let positive@Int -> Int: { n |
    n < 0 ~ if { panic { "負の数です: " + n } }
    n
}
-1 ~ positive ~ outln
// 負の数です: -1
```

起きた例外や `panic` は、`{ … } ~ try` か、戻り値の型 `Result<T>` で受け止めます（[くわしく](05-maybe-and-seq.md#result--失敗するかもしれない値)）。検査例外の宣言（`throws`）はありません。
