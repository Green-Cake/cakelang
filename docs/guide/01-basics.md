# 1. 基本

[目次](../../README.md#文法ガイド) ・ 次: [関数](02-functions.md)

## 文と改行

文は改行で終わります。1 行に続けて書くときだけ `;` で区切ります。`main` メソッドもクラスもいらず、ファイルの上から順に実行されます。

```java
public class Main {
    public static void main(String[] args) {
        int x = 5;
        int y = 6;
        System.out.println(x + y);   // => 11
    }
}
```

```cake
let x: 5; let y: 6
x + y ~ outln
// => 11
```

式の途中で改行できるのは、次のところです。

- 演算子、`:`、`,` のすぐ後
- `( )` と `[ ]` の中のどこでも（`{ }` の中に入ると、また改行が文の区切りになる）

```cake
let a: 1 +
    2
let b: (1
    + 2)
a = b ~ outln
// => true
```

演算子を次の行の先頭に置く書き方は、`( )` の中でだけ使えます。

## コメント

`//` から行末までです。`/* … */` はありません。

## 出力

| Java | Cake |
|---|---|
| `System.out.println(x);` | `x ~ outln` |
| `System.out.print(x);` | `x ~ out` |
| `System.out.println();` | `unit ~ outln` |

`outln` は、文字列だけでなく、どんな値でも受け取ります。

## リテラル

| 種類 | Java | Cake |
|---|---|---|
| 整数 | `10`、`10L` | `10`、`10L` |
| 小数 | `1.5`、`1.5f` | `1.5`、`1.5f` |
| 真偽値 | `true`、`false` | `true`、`false` |
| 文字列 | `"a\n"` | `"a\n"` |
| 複数行の文字列 | `"""` … `"""` | 普通の `"…"` の中で改行できる |
| 文字 | `'a'` | なし（1 文字の文字列を使う） |
| 値がないこと | `null` | なし（[`T?`](05-maybe-and-seq.md) を使う） |
| 戻り値がないこと | `void` | `unit`（型は `Unit`） |
| 列 | `List.of(1, 2)` | `#(1, 2)` |

文字列で使えるエスケープは `\n`、`\t`、`\r`、`\"`、`\\` です。文字列への変数の埋め込みはないので、`+` でつなぎます。

```cake
"1 行目
2 行目" ~ outln
// => 1 行目
// => 2 行目

"n = " + 1 + 2 ~ outln      // 左から順につながる（Java と同じ）
// => n = 12
"n = " + (1 + 2) ~ outln
// => n = 3
```

`0x1F` や `1_000`、`1e9` の書き方はありません。

## 変数

`let` は変えられない変数、`var` は変えられる変数です。Java では何も付けないと変えられますが、Cake ではどちらかを必ず選びます。

```java
void main() {
    final int limit = 10;
    int count = 0;
    count = count + 1;
    String name = "cake";
    System.out.println(count < limit);   // => true
}
```

```cake
let limit: 10
var count: 0
count: count + 1            // 代入も : で書く
let name@String: "cake"     // 型を書くなら @
count < limit ~ outln
// => true
```

- 名前と値を結ぶのは、宣言でも代入でも `:` です。`=` は「等しいか」を調べる演算子です。
- 型は、書かなければ値から決まります。
- 宣言と同時に、必ず値を決めます。`int x;` のような宣言はありません。
- `+=` や `++` はありません。`count: count + 1` と書きます。
- 代入は文なので、式の途中には書けません。

`let` への代入は、実行する前にエラーになります。

```cake-error
let a: 1
a: 2
// 型エラー: let には再代入できません: a
```

### 名前の規則

名前には文字、数字、`_` を使えます。日本語も使えます。次の語はキーワードなので、変数名にできません。

`let` `var` `true` `false` `unit` `use` `namespace` `return` `self` `Self` `super` `Super` `trait` `impl` `enum` `match` `inline`

`if`、`for`、`map`、`size` などは、キーワードではなく組み込みの関数です。ファイルの直下では同じ名前を宣言できませんが、ブロックの中や、型と `namespace` のメンバーには使えます。型の名前は大文字で始めます。

### スコープ

`{ }` の中の宣言は、その中でだけ見えます。Java と違い、内側で外側と同じ名前を宣言できます。

```cake
let x: 1
let inner: run {        // run は、ブロックをその場で実行する関数
    let x: 2
    x * 10
}
inner ~ outln
// => 20
x ~ outln
// => 1
```

名前の後に `!` を付けると、隠されていても、いちばん外側の名前を指します。組み込みの関数と同じ名前を、ブロックの中で使ったときなどに役立ちます。

```cake
let shift: { xs@Seq<Int>, map@Int |        // 引数の map が、組み込みの map を隠す
    xs ~ map! { x | x + map } ~ collect
}
(#(1, 2), 10) ~ shift ~ outln
// => [11, 12]
```

## 分解

値の中身を、まとめて変数に取り出せます。レコードなら、フィールドの数だけ名前を並べます。使わないところは `_` にします。

```java
record Point(int x, int y, int z) {}

void main() {
    if (new Point(1, 2, 3) instanceof Point(var x, var _, var z)) {
        System.out.println(x + z);   // => 4
    }
}
```

```cake
let Point: [x@Int, y@Int, z@Int]

let (x, _, z): (1, 2, 3) ~ Point
x + z ~ outln
// => 4
```

列（`Seq`）を分解するときは、`_` で始まる名前を、必ず 1 つだけ書きます。場所は先頭、真ん中、最後のどこでもかまいません。そこに残りの要素が入ります。使うときは `_` を取った名前になります。

```cake
let xs: #(1, 2, 3, 4)

let (first, _rest): xs
first ~ outln
// => 1
rest ~ outln
// => [2, 3, 4]

let (_init, last): xs           // 先頭側をまとめる
init ~ outln
// => [1, 2, 3]
last ~ outln
// => 4

let (head, _mid, tail): xs      // 真ん中をまとめる
mid ~ outln
// => [2, 3]
head + tail ~ outln
// => 5

let (one, two, _): xs           // 残りを使わない
one + two ~ outln
// => 3
```

`var (a, b): …` と書けば、取り出した変数を後で変えられます。enum の値の分解は [enum と match](06-enum-and-match.md#let-で受け取る) にあります。

## 演算子

上にあるものほど強く結び付きます。

| 演算子 | 意味 | Java では |
|---|---|---|
| `x$name`、`T.name` | メンバー | `x.name()`、`T.name` |
| `-a` | 符号の反転 | `-a` |
| `*` `/` `%` | 掛け算、割り算、余り | 同じ |
| `xs#i` | 要素の取り出し | `xs.get(i)`、`xs[i]` |
| `f & g` | 関数の合成 | `f.andThen(g)` |
| `+` `-` | 足し算（文字列や列の連結も）、引き算 | 同じ |
| `a..b` `a..<b` | 範囲。`..<` は右端を含まない | `IntStream.rangeClosed`、`range` |
| `=` `!=` | 等しい、等しくない | `a.equals(b)`、`!a.equals(b)` |
| `<` `>` `<=` `>=` | 大小 | 同じ |
| `&&` | かつ（短絡評価） | 同じ |
| `\|\|` | または（短絡評価） | 同じ |
| `x ~ f` | 関数に渡す | `f(x)` |
| `a ? b` | `a` に値がなければ `b` | `a.orElse(b)` |

`*`、`/`、`%`、`#`、`&` は同じ強さで、左から順に計算します。

```cake
2 + 3 * 4 ~ outln
// => 14
7 / 2 ~ outln          // Int どうしは切り捨て
// => 3
7 / 2.0 ~ outln
// => 3.5
#(10, 20, 30)#1 + 5 ~ outln
// => 25
```

`!`（否定）はありません。`~ not` を使います。三項演算子の代わりは [`if`](03-control-flow.md) です。ビット演算子もありません。

```cake
true ~ not ~ outln
// => false
```

### `~` は弱い

`~` は計算や比較より弱いので、`1 + 2 ~ outln` は `3` を出力します。反対に、呼び出した結果を計算に使うときは `( )` で囲みます。

```cake
let twice@Int -> Int: { n | n * 2 }

3 + 4 ~ twice ~ outln          // (3 + 4) ~ twice
// => 14
3 + (4 ~ twice) ~ outln
// => 11
```

`&&` と `||` のすぐ前に `~` があると、間違えやすいのでエラーになります。

```cake-error
let even@Int -> Bool: { n | n % 2 = 0 }
4 ~ even && true ~ outln
// パースエラー: && と || は ~ より先に結び付くので、(値 ~ 関数) のように ( ) で囲んでください
```

### `=` は中身を比べる

Java の `==` は、オブジェクトでは同じ実体かどうかを調べます。Cake の `=` は、数、文字列、レコード、enum、`Seq` の中身を比べます。比べ方は、型ごとに [`@Eq`](07-traits.md#eqhashautohash) で変えられます。

```java
void main() {
    String a = new String("abc");
    System.out.println(a == "abc");        // => false
    System.out.println(a.equals("abc"));   // => true
}
```

```cake
"ab" + "c" = "abc" ~ outln
// => true
1 = 1.0 ~ outln               // 数は、型が違っても値で比べる
// => true
```

列（`Seq`）は、要素を先頭から順に比べます。作り方が違っても、中身が同じなら等しくなります。

```cake
#(1, 2, 3) = #(1, 2, 3) ~ outln
// => true
#(2, 4)$map { x | x / 2 } = #(1, 2) ~ outln
// => true
```

## 数の型

`Int`、`Long`、`Short`、`Byte`、`Float`、`Double` があり、Java の同じ名前の型と同じ大きさです。違う型の数を計算すると、広いほうの型になります。

型を書いた場所では、広い型へ自動で変わります。狭くするときは、`toInt` などを通します。

```java
void main() {
    double d = 3;
    int n = (int) 3.99;
    System.out.println(d + " " + n);   // => 3.0 3
}
```

```cake
let d@Double: 3
d ~ outln
// => 3.0
3.99 ~ toInt ~ outln           // 切り捨て
// => 3
2.5 ~ round ~ outln            // 四捨五入して Int にする
// => 3
```

変換の関数は `toInt`、`toLong`、`toFloat`、`toDouble`、`toShort`、`toByte`、`toChar`、`round` です。文字列から数へは、失敗しうるので `tryInt` と `tryDouble` を使います（[`T?`](05-maybe-and-seq.md)）。

自動で広がるのは、宣言、代入、レコードのフィールドです。**Cake の関数の引数では広がりません。**

```cake-error
let half@Double -> Double: { x | x / 2 }
5 ~ half ~ outln               // 5.0 ~ half と書く
// 型が合いません（期待: Double、実際: Int）
```
