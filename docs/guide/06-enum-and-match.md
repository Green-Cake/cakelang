# 6. enum と match

前: [T? と Seq](05-maybe-and-seq.md) ・ [目次](../../README.md#文法ガイド) ・ 次: [trait と演算子](07-traits.md)

## enum

「いくつかの形のうち、どれか 1 つ」を表す型です。Java の `enum` と違い、形（バリアント）ごとに別のフィールドを持てます。Java なら `sealed interface` と `record` を組み合わせるところです。

```java
sealed interface Shape {
    record Circle(double r) implements Shape {}
    record Rect(double w, double h) implements Shape {}
    enum Dot implements Shape { DOT }
}

static double area(Shape s) {
    return switch (s) {
        case Shape.Circle(var r) -> 3.0 * r * r;
        case Shape.Rect(var w, var h) -> w * h;
        case Shape.Dot d -> 0.0;
    };
}

void main() {
    System.out.println(area(new Shape.Circle(2)));    // => 12.0
    System.out.println(area(new Shape.Rect(2, 3)));   // => 6.0
}
```

```cake
let Shape: enum {
    Circle[r@Double]
    Rect[w@Double, h@Double]
    Dot                          // フィールドのないもの
}

let area@Shape -> Double: match {
    Circle[r] => 3.0 * r * r
    Rect[w, h] => w * h
    Dot => 0.0
}

2.0 ~ Shape.Circle ~ area ~ outln
// => 12.0
(2.0, 3.0) ~ Shape.Rect ~ area ~ outln
// => 6.0
Shape.Dot ~ area ~ outln         // フィールドがなければ、そのまま値
// => 0.0
```

- バリアントの名前は大文字で始めます。1 行に並べるときは `;` で区切ります。
- 型として使うのは `Shape` です。`Shape.Circle` のように、1 つのバリアントだけを型にすることもできます。
- Java の普通の `enum` のように、フィールドのないバリアントだけを並べてもかまいません。

## match

`match { パターン => 式 }` は、**値を受け取る関数**です。Java の `switch` は値を渡す場所が決まっていますが、`match` はほかの関数と同じように `~` で渡したり、変数に入れたりできます。

```java
static String name(int n) {
    return switch (n) {
        case 0 -> "ゼロ";
        case 1 -> "いち";
        default -> "たくさん";
    };
}

void main() {
    System.out.println(name(1));   // => いち
}
```

```cake
let name@Int -> String: match {
    0 => "ゼロ"
    1 => "いち"
    _ => "たくさん"
}
1 ~ name ~ outln
// => いち

// その場で使う
"b" ~ match { "a" => 1; "b" => 2; _ => 0 } ~ outln
// => 2
```

枝は上から順に調べます。`break` はいりません。枝で複数の文を実行するときは `{ }` で囲みます。

### パターンの種類

| パターン | 合うもの |
|---|---|
| `_` | 何でも |
| `x`（小文字で始まる名前） | 何でも。その名前で受け取る |
| `0`、`-1.5`、`"a"`、`true`、`unit` | 等しい値 |
| `Circle[r]` | そのバリアント。フィールドを受け取る |
| `Circle` | そのバリアント。フィールドは見ない |
| `Shape.Circle[r]` | 同じ。enum の名前を付けた書き方 |
| `Node[Leaf, x, _]` | 入れ子 |
| `Person[name, _]`、`Person[age: a]` | [レコード](#レコードのパターン)。名前を付けると、書いたフィールドだけを見る |
| `#()`、`#(a, b)`、`#(a, _rest)` | [列](#列と-dict-のパターン)。`_名前` は残りの要素 |
| `#("key": v)` | [`Dict`](#列と-dict-のパターン)。書いたキーだけを見る |
| `[\| a, b; c, d \|]`、`[\| n x n \|]` | [行列](#行列のパターン) |

enum の名前（`Shape.`）は、`match` に渡る型が決まっていれば省けます。決まらないときはエラーになるので、`match` の型か、パターンに enum の名前を書いてください。

1 つのパターンの中で、同じ名前は 2 回使えません（行列だけは、等しいことを表します）。

### 条件を付ける

パターンの後に `| 条件` と書くと、条件も成り立つときだけ、その枝になります。Java の `when` にあたります。

```java
static String kind(Integer n) {
    return switch (n) {
        case 0 -> "ゼロ";
        case Integer x when x < 0 -> "負";
        case Integer x when x > 100 -> "大きい";
        default -> "ふつう";
    };
}

void main() {
    System.out.println(kind(-5));   // => 負
}
```

```cake
let kind@Int -> String: match {
    0 => "ゼロ"
    x | x < 0 => "負"
    x | x > 100 => "大きい"
    _ => "ふつう"
}
-5 ~ kind ~ outln
// => 負
```

条件には、パターンで受け取った名前を使えます。条件が `false` なら、次の枝を調べます。条件の中で `~` を使うときは、`&&` や `||` とつなぐ前に `( )` で囲みます。

### レコードのパターン

レコードは `型名[…]` で受け取ります。フィールドは、順番に全部並べるか、`名前: パターン` で必要なものだけを書きます。名前を付ける書き方は、enum のバリアントでも使えます。

```java
record Person(String name, int age, String city) {}

static String greet(Person p) {
    return switch (p) {
        case Person(var n, var a, var c) when n.equals("Ann") -> "Ann は " + a + " 歳";
        case Person(var n, var a, var c) when c.equals("東京") -> "東京の " + n;
        case Person(var n, var a, var c) -> n;
    };
}

void main() {
    System.out.println(greet(new Person("Bob", 20, "東京")));   // => 東京の Bob
}
```

```cake
let Person: [name@String, age@Int, city@String]

let greet@Person -> String: match {
    Person["Ann", a, _] => "Ann は " + a + " 歳"
    Person[city: "東京", name: n] => "東京の " + n
    Person[name: n] => n
}
("Bob", 20, "東京") ~ Person ~ greet ~ outln
// => 東京の Bob
```

親の型や trait の値は、子の型や実装した型のパターンで分けられます。

```cake
let Animal: [age@Int]
let Dog: [age@Int, name@String] <- Animal[age]

let show@Animal -> String: match { Dog[_, name] => "犬の " + name; Animal[a] => a + " 歳の動物" }
(3, "ポチ") ~ Dog ~ show ~ outln
// => 犬の ポチ
5 ~ Animal ~ show ~ outln
// => 5 歳の動物
```

### 列と Dict のパターン

`#(…)` は、要素の数まで合う列に合います。`_名前` を 1 つだけ入れると、残りの要素をその名前（`_` を除いたもの）で受け取ります。`_` だけなら、要素 1 つです。Java には、これにあたるものはありません。

```cake
let sum@Seq<Int> -> Int: match {
    #() => 0
    #(x, _rest) => x + (rest ~ sum)
}
#(1, 2, 3) ~ sum ~ outln
// => 6

#(1, 2, 3, 4) ~ match { #(a, _mid, z) => a + z; _ => 0 } ~ outln
// => 5
```

`#("key": パターン)` は `Dict` に合います。書いていないキーがあっても合います。キーには、数、文字列、`true`、`false` だけを書けます。

```cake
let area@Dict<String, Double> -> Double: match {
    #("w": w, "h": h) => w * h
    #("r": r) | r > 0.0 => r * r * 3.0
    _ => 0.0
}
#("w": 2.0, "h": 5.0, "color": 1.0) ~ area ~ outln
// => 10.0
#("r": 1.0) ~ area ~ outln
// => 3.0
```

パターンは入れ子にできるので、JSON のような深い値もまとめて受け取れます。

```cake
use `json`

let j: ("{\"type\": \"user\", \"tags\": [\"a\", \"b\"]}" ~ Json.parse)$get
j ~ match {
    Json.Obj[#("type": Json.Str["user"], "tags": Json.Arr[#(Json.Str[t], _r)])] => t + " ほか " + r$size
    _ => "ほか"
} ~ outln
// => a ほか 1
```

`$map` などの、使うときに計算する列は、枝を調べるたびに計算し直します。重い計算や表示をする列は、`~ collect` してから渡してください。

### 書き忘れはエラーになる

enum の `match` に足りないバリアントがあると、型エラーになります。後からバリアントを足したときに、直すところが分かります。

```cake-error
let Shape: enum { Circle[r@Double]; Dot }
let area@Shape -> Double: match {
    Circle[r] => 3.0 * r * r
}
// 型エラー: match が Shape を網羅していません（足りない: Dot）
```

入れ子の中の漏れも調べます。条件の付いた枝は、合わないことがあるので数えません。

```cake-error
let many@Seq<Int>? -> Int: match {
    Value[#()] => 0
    Value[#(a)] => 1
    Null => -1
}
// 型エラー: match が Maybe を網羅していません（足りない: Value[#(_, _, …)]）
```

`match` に直接渡した数、文字列、列、`Dict`、レコードでは調べません。どの枝にも合わなければ、実行時にエラーで止まります。

### let で受け取る

パターンは `let` でも使えます。合わなければ、実行時にエラーで止まります。

```cake
let Shape: enum { Circle[r@Double]; Dot }
let s: 2.0 ~ Shape.Circle

let Shape.Circle[r]: s
r ~ outln
// => 2.0
```

### 行列のパターン

[`matrix` ライブラリ](../../README.md#標準ライブラリ)を読み込むと、行列を `[| … |]` で書け、パターンにも使えます。行は `;` で区切ります。Java には、これにあたるものはありません。

```cake
use `matrix`

let det@Matrix -> Double: match {
    [| a |] => a
    [| a, b; c, d |] => a * d - b * c      // 要素を受け取る
    [| n x n |] => 0.0                     // 行数と列数を受け取る。同じ名前は、等しいときだけ合う
    [| r x c |] => panic { "正方行列ではありません: " + r + "x" + c }
}
[| 1, 2; 3, 4 |] ~ det ~ outln
// => -2.0

let [| p, q |]: [| 5, 6 |]                 // let でも使える
p + q ~ outln
// => 11.0
```

## 型引数と再帰

型引数は、enum の名前の後に `<T!>` と書きます。自分自身をフィールドに持つこともできます。

```java
sealed interface Tree<T> {
    record Leaf<T>() implements Tree<T> {}
    record Node<T>(Tree<T> left, T value, Tree<T> right) implements Tree<T> {}
}

static <T> int count(Tree<T> t) {
    return switch (t) {
        case Tree.Leaf<T>() -> 0;
        case Tree.Node<T>(var l, var v, var r) -> count(l) + 1 + count(r);
    };
}

void main() {
    Tree<String> leaf = new Tree.Leaf<>();
    System.out.println(count(new Tree.Node<>(leaf, "a", leaf)));   // => 1
}
```

```cake
let Tree<T!>: enum {
    Leaf
    Node[left@Tree<T!>, value@T!, right@Tree<T!>]
}

let count@Tree<T!> -> Int: match {
    Leaf => 0
    Node[l, _, r] => (l ~ count) + 1 + (r ~ count)
}

(Tree.Leaf, "a", Tree.Leaf) ~ Tree.Node ~ count ~ outln
// => 1
```

標準の `Maybe<T>` も、`Value[value@T!]` と `Null` を持つ enum です。

## 共通のメンバー

enum の本体には、バリアントと混ぜて、共通のメンバーを書けます。Java の interface の `default` メソッドと、抽象メソッドにあたります。

```java
sealed interface Animal {
    String cry();                                  // 実装が必要
    default String loud() { return cry() + "!"; }  // 既定の実装

    record Dog(String name) implements Animal {
        public String cry() { return name + ": ワン"; }
    }
    record Cat() implements Animal {
        public String cry() { return "ニャー"; }
        public String loud() { return Animal.super.loud() + "!!"; }
    }
}

void main() {
    System.out.println(new Animal.Dog("ポチ").loud());   // => ポチ: ワン!
    System.out.println(new Animal.Cat().loud());         // => ニャー!!!
}
```

```cake
let Animal: enum {
    Dog[name@String] {
        impl let cry: { self | $name + ": ワン" }
    }
    Cat {
        impl let cry: { self | "ニャー" }
        impl let loud: { self | super$loud + "!!" }
    }

    let cry@Self -> String                // 値のない let は、バリアントごとに実装する
    let loud: { self | self$cry + "!" }   // 既定の実装。上書きしてもよい
}
("ポチ" ~ Animal.Dog)$loud ~ outln
// => ポチ: ワン!
Animal.Cat$loud ~ outln
// => ニャー!!!
```

- バリアントの本体での実装と上書きは、どちらも `impl let` です。実装を忘れると型エラーになります。
- 上書きしたメンバーの中では、`super$loud` で元の実装を呼べます。
- バリアントだけのメンバーは、`impl` を付けずに `let` で書きます。
- 本体の中の `Self` は enum を指します。`Self.Cat` のようにバリアントも使えます。
- [trait](07-traits.md) や Java の interface の実装も、enum の本体に `@Trait { … }` と書けます。
