# 9. 型

前: [継承](08-inheritance.md) ・ [目次](../../README.md#文法ガイド) ・ 次: [モジュールと Java](10-modules-and-java.md)

## 型の書き方

型は `@` の後に書きます。書ける場所は、変数、関数の引数、フィールド、trait のメンバーです。

| Cake | Java | 意味 |
|---|---|---|
| `Int`、`Long`、`Short`、`Byte` | `int`、`long`、`short`、`byte` | 整数 |
| `Double`、`Float` | `double`、`float` | 小数 |
| `Bool`、`Char` | `boolean`、`char` | 真偽値、文字 |
| `String` | `String` | 文字列 |
| `Unit` | `void` | 戻り値がない |
| `_` | `Object`（に近い） | 動的な型 |
| `T?` | `Optional<T>` | 値がないかもしれない |
| `Seq<T>` | `List<T>` | 列 |
| `A -> B` | `Function<A, B>` | 関数 |
| `A -> B -> C` | `BiFunction<A, B, C>` | 引数が 2 つの関数 |
| `inline (A -> B) -> C` | なし | [受け取った関数を、その場で実行する](02-functions.md#inline-の引数)関数 |
| `Box<Int>` | `Box<Integer>` | 型引数を決めた型 |
| `T!` | `T` | 型引数 |
| `Self` | その型の名前 | 本体を書いている型 |
| `java.util.List`、`Color` | 同じ | Java のクラス（後ろのものは `use` が必要） |

- `->` は右から結び付きます。`Int -> Int -> Int` は `Int -> (Int -> Int)` です。関数を受け取るときは `(Int -> Int) -> Int` と、`( )` で囲みます。
- `?` は `->` より強く結び付きます。`Int -> Int?` は「`Int?` を返す関数」です。関数がないかもしれないときは `(Int -> Int)?` と書きます。
- `int` と `Integer` の区別はありません。

型の別名は、`let` で付けられます。

```cake
let Point: [x@Int, y@Int]
let Pixel: Point
let p@Pixel: (1, 2) ~ Point
p$x ~ outln
// => 1
```

どちらも同じ型です。表示に使う型の名前は、後から付けたほう（`Pixel`）になります。

## 推論

Java の `var` は、ローカル変数の型だけを推論します。Cake は、関数の引数、戻り値、型引数も、使われ方から決めます。

```java
void main() {
    var n = 1;                                              // int
    java.util.function.Function<Integer, Integer> inc = x -> x + 1;   // 書く必要がある
    System.out.println(inc.apply(n));                       // => 2
}
```

```cake
let n: 1                      // Int
let inc: { x | x + 1 }        // 数を足しているので決まる
n ~ inc ~ outln
// => 2
```

決まらないときや、間違いを早く見つけたいときに注釈を書きます。注釈を書くとよいのは、次のところです。

- ほかのファイルや Java から使う関数
- 自分自身を呼ぶ関数
- trait の、値のないメンバー（必須）

## 型引数

型の中で `T!` のように `!` を付けた名前が、型引数になります。Java のように、使う前に `<T>` と宣言する必要はありません。

```java
static <T> T first(java.util.List<T> xs, T other) {
    return xs.isEmpty() ? other : xs.get(0);
}

void main() {
    System.out.println(first(java.util.List.of(3, 1), 0) + 1);   // => 4
}
```

```cake
let first@Seq<T!> -> T! -> T!: { xs, other | xs$first ? other }
((#(3, 1), 0) ~ first) + 1 ~ outln
// => 4
```

宣言として書いてもかまいません。意味は同じです。

```cake
let swap<A!, B!>@(A! -> B! -> Seq) -> B! -> A! -> Seq: { f, b, a | (a, b) ~ f }
({ a, b | #(a, b) }, 1, "x") ~ swap ~ outln
// => [x, 1]
```

| | 型引数の書き方 |
|---|---|
| 関数 | `let id@T! -> T!: …` |
| レコード | `let Box: [value@T!]`（宣言はいらない） |
| enum | `let Tree<T!>: enum { … }`（宣言が必要） |
| trait | `let Box<T!>: trait { … }`（宣言が必要） |

- 省略した型引数は、動的な型 `_` になります。
- Java の `<T extends Comparable<T>>` のような制限は書けません。`? extends T` のようなワイルドカードもありません。`Seq<Dog>` は、そのまま `Seq<Animal>` の場所に渡せます。
- Java と同じく、型引数は型検査だけで使い、実行時には残りません。

型の本体では、`T!` はその型の型引数、`Self` は型引数の付いたその型を指します。Java のインスタンスメソッドの中の `T` と同じです。

```cake
let Cell: [v@T!] {
    let with@T! -> Self -> Self: { x, self | x ~ Self }
}
let c: (6 ~ (5 ~ Cell)$with)     // Cell<Int>
c$v + 1 ~ outln
// => 7
```

関数の中で、値の型に `T!` と書いたとき（`var y@T!: x`）も、囲んでいる関数の `T!` を指します。

## 動的な型 `_`

型検査をしたくないところに `_` と書きます。Java の `Object` と違い、キャストせずにメンバーを呼べます。間違っていれば、実行したときにエラーになります。

```java
void main() {
    Object v = "cake";
    System.out.println(((String) v).length());   // => 4
}
```

```cake
let v@_: "cake"
v$length ~ outln
// => 4
```

## is と型の絞り込み

`(値, 型) ~ is` は、Java の `instanceof` です。`if` の中と、`&&` の右側では、調べた型として使えます。

```java
class Animal {}
class Dog extends Animal { String bark() { return "ワン"; } }

static String sound(Animal a) {
    if (a instanceof Dog d) return d.bark();
    return "…";
}

void main() {
    System.out.println(sound(new Dog()));   // => ワン
}
```

```cake
let Animal: [name@String]
let Dog: [name@String] <- Animal[name] { let bark: { self | "ワン" } }

let sound@Animal -> String: { a |
    (a, Dog) ~ is ~ if { a$bark } { "…" }     // ここでは a が Dog として使える
}
"ポチ" ~ Dog ~ sound ~ outln
// => ワン
"タマ" ~ Animal ~ sound ~ outln
// => …
```

- 絞り込まれるのは、`let` の変数と引数だけです。`var` は途中で変わりうるので、絞り込みません。
- else の側の型は変わりません。
- Java の `(Dog) a` のようなキャストはありません。
- 型引数は調べられません。`(xs, Seq) ~ is` は、要素の型を見ません。

値の種類で分けるだけなら、[オーバーロード](02-functions.md#オーバーロード)や [enum](06-enum-and-match.md) のほうが短く書けます。

## 型を値として渡す

型の名前は、引数に渡せます。受け取る側は `Type<T!>` と書くと、渡した型から `T!` が決まります。Java の `Class<T>` に当たります。

```cake
use `json`

let P: [x@Int]
let load@Type<T!> -> String -> Result<T!>: { t, s | (s, t) ~ Json.read }
((P, "{\"x\": 5}") ~ load)$get$x + 1 ~ outln
// => 6
```

## 型エラーはまとめて出る

型検査は、間違いを見つけても最後まで続け、見つかった型エラーをまとめて表示します。1 つでもあれば、プログラムは実行しません。

```
let double@Int -> Int: { n | n * 2 }
"21" ~ double ~ outln
(5 ~ duoble) + 1 ~ outln
```

```
エラー: main.cake:2:1: 型エラー: 1番目の引数: 型が合いません（期待: Int、実際: String）
エラー: main.cake:3:6: 型エラー: 未定義の変数: duoble
エラーは 2 件です
```

- 間違いのあった値は、どの型とも合うものとして扱います。上の 3 行目で、`+` のエラーが続けて出ることはありません。
- Java と同じく、構文エラーがあると型検査はしません。構文エラーは、最初の 1 つだけを表示します。

## 型検査をしないモード

`run`、`check`、`jar` は、実行の前にプログラム全体の型を検査します。`itr` は型を検査せずに動かします。書きかけのコードを試すのに使えますが、`itr` で動いても `run` で型エラーになることがあります。
