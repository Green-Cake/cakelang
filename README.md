# Cake

Cake は、JVM で動く静的型付きのプログラミング言語です。処理系は Kotlin で書かれています。

値を `~` で関数に流していく書き方を中心に、レコード、trait、enum とパターンマッチ、null のない `T?` を備えています。Java のクラスをそのまま使え、Cake で書いたものを Java から普通のクラスとして使うこともできます。

```cake
let Item: [name@String, price@Int] {
    let discounted: { percent, self | $price - $price * percent / 100 }
}

let items: #(("tea", 300) ~ Item, ("cake", 500) ~ Item, ("jam", 800) ~ Item)

let picked: items$filter { i | i$price >= 500 }
picked ~ for { i | i$name + ": " + (10 ~ i$discounted) ~ outln }
// => cake: 450
// => jam: 720
```

`// =>` の行は、その例を実行したときの出力です。

## 目次

- [設計の考え方](#設計の考え方)
- [動かしてみる](#動かしてみる)
- [Java との違い（早見表）](#java-との違い早見表)
- [Java と比べながら見る Cake](#java-と比べながら見る-cake)
- [Java と一緒に使う](#java-と一緒に使う)
- [標準ライブラリ](#標準ライブラリ)
- [今の制限](#今の制限)
- [開発](#開発)

## 設計の考え方

**値は左から右へ流れる。** 関数の呼び出しは `f(x)` ではなく `x ~ f` と書きます。処理の順番と、読む順番が同じになります。

**構文を増やさず、関数で済ませる。** `if`、`for`、`loop` は構文ではなく、ブロックを受け取るただの関数です。自分で作った関数も、同じ見た目で使えます。

**関数は 1 つずつ引数を受け取る。** すべての関数がカリー化されていて、途中まで渡せば残りを待つ関数になります。メソッドの `self` が最後の引数なのも、途中まで渡した関数を作りやすくするためです。

**変わらないことが基本。** `let` で宣言した名前、レコードのフィールド、`Seq` は変更できません。変えたいときは、一部だけを変えたコピーを作ります。変わる変数には `var` と書きます。

**「ない」を型で表す。** Cake に `null` リテラルはありません。値がないかもしれないことは `T?` と書き、`?` や `match` で取り出します。

**型は書かなくても検査する。** 型の多くは推論され、プログラム全体を実行の前に検査します。型を決めたくないところでは `_`（動的な型）も選べます。

**JVM の上で、Java と行き来する。** レコードはクラス、trait は interface、enum は sealed interface になります。Java のライブラリはそのまま使えます。

## 動かしてみる

JDK 24 以上が必要です。`hello.cake` を作ります。

```cake
"Hello, Cake!" ~ outln
// => Hello, Cake!
```

Windows:

```powershell
.\gradlew.bat -q -I docs/cake-dev.init.gradle.kts cake --args="run hello.cake"
```

macOS / Linux:

```sh
sh gradlew -q -I docs/cake-dev.init.gradle.kts cake --args="run hello.cake"
```

| モード | 動き |
|---|---|
| `run ファイル` | 型検査をして JVM のバイトコードにコンパイルし、その場で実行する |
| `check ファイル` | 型検査をしてから、インタプリタで実行する |
| `itr ファイル` | 型検査をせずに、インタプリタで実行する |
| `jar ファイル 出力.jar [パッケージ]` | 単独で動く jar に書き出す。Java のライブラリとしても使える |

## Java との違い（早見表）

| | Java | Cake |
|---|---|---|
| 呼び出し | `f(x)`、`f(a, b)` | `x ~ f`、`(a, b) ~ f` |
| 変えられない変数 | `final int n = 1;` | `let n: 1` |
| 変えられる変数と代入 | `int n = 1; n = 2;` | `var n: 1` と `n: 2` |
| 型の注釈 | `String s` | `s@String` |
| 等しいか | `a.equals(b)`（参照の比較は `==`） | `a = b` |
| ラムダ | `(a, b) -> a + b` | `{ a, b \| a + b }` |
| 途中までの適用 | ラムダを書いて包む | そのまま `1 ~ add` |
| `if`、`for` | 文 | 関数 |
| メンバー | `obj.name`、`obj.name()` | `obj$name` |
| 静的なメンバー | `Type.name` | `Type.name` |
| データのクラス | `record P(int x) {}` | `let P: [x@Int]` |
| 値を作る | `new P(1)` | `1 ~ P` |
| 一部を変えたコピー | 自分で書く | `p ~ [x: 2]` |
| 値がないこと | `null`、`Optional<T>` | `T?`（`Maybe<T>`） |
| interface | `interface` / `implements` | `trait` / `@Trait { impl let … }` |
| 直和型 | `sealed interface` と `record` | `enum` |
| 継承 | `class T extends U` | `let T: [...] <- U[...]` |
| 演算子の定義 | できない | `@Add`、`@Mul` などの trait |
| 型引数の宣言 | `<T> T id(T x)` | `let id@T! -> T!` |
| 検査例外 | ある | ない |
| 文の終わり | `;` | 改行 |

## Java と比べながら見る Cake

### 1. 呼び出しは左から右へ

Java では、処理を重ねるほど内側から外側へ読むことになります。

```java
static int twice(int n) { return n * 2; }
static int inc(int n) { return n + 1; }

void main() {
    System.out.println(inc(twice(5)));   // 11
}
```

Cake では、書いた順に進みます。

```cake
let twice@Int -> Int: { n | n * 2 }
let inc@Int -> Int: { n | n + 1 }

5 ~ twice ~ inc ~ outln
// => 11

// & は関数の合成
let both: twice & inc
5 ~ both ~ outln
// => 11
```

`~` は `+` や比較より弱いので、`1 + 2 ~ outln` は `3` を出力します。

### 2. `:` は「名前と値を結ぶ」、`=` は「等しい」

代入にも宣言にも `:` を使い、`=` は等しいかどうかだけを表します。`==` はありません。

```cake
let limit: 10          // 変えられない
var count@Int: 0       // 変えられる。型は @ で書く
count: count + 10      // 代入
count = limit ~ outln  // 比較
// => true

// 文字列やレコードも、中身を比べる
let P: [x@Int, y@Int]
((1, 2) ~ P) = ((1, 2) ~ P) ~ outln
// => true
```

### 3. 引数を途中まで渡せる

関数はすべてカリー化されています。Java なら `Function<Integer, Function<Integer, Integer>>` を手で組み立てるところです。

```cake
let add: { a, b | a + b }

(1, 2) ~ add ~ outln
// => 3

let addTen: 10 ~ add      // 1 つだけ渡すと、残りを待つ関数になる
5 ~ addTen ~ outln
// => 15
addTen ~ #(1, 2, 3)$map ~ outln
// => [11, 12, 13]
```

引数が 1 つなら、名前を省いて `it` と書けます。

```cake
let square@Int -> Int: { it * it }
7 ~ square ~ outln
// => 49
```

### 4. `if` も `for` も関数

`if` は、真偽値とブロックを受け取る関数です。式なので、そのまま値になります。

```cake
let sign@Int -> String: { n |
    n < 0 ~ if { "負" } { "0 以上" }
}
-5 ~ sign ~ outln
// => 負

1..3 ~ for { i | i * 10 ~ outln }
// => 10
// => 20
// => 30
```

ブロックは関数なので、制御構文のように見えるものを自分で作れます。

```cake
// 条件は最後の引数。ブロックを先に渡した unless { … } が、条件を待つ関数になる
let unless: { body@(Unit -> Unit), cond@Bool | cond ~ if { unit } { unit ~ body } }

false ~ unless { "実行された" ~ outln }
// => 実行された
```

### 5. レコードとメソッド

Java の `record` に近いものです。メソッドは型の本体に書き、`self` を最後の引数として受け取ります。`$w` は `self$w` を縮めた書き方です。

```java
record Rect(double w, double h) {
    double area() { return w * h; }
    Rect withW(double w) { return new Rect(w, h); }   // 項目ごとに書く
}
```

```cake
let Rect: [w@Double, h@Double] {
    let area: { self | $w * $h }
    let scaled: { k, self | ($w * k, $h * k) ~ Self }
}

let r: (2.0, 3.0) ~ Rect
r$area ~ outln
// => 6.0
2.0 ~ r$scaled ~ outln
// => Rect(w=4.0, h=6.0)

r ~ [w: 5.0] ~ outln      // 一部を変えたコピー。元の r は変わらない
// => Rect(w=5.0, h=3.0)

let (w, h): r             // 分解
w + h ~ outln
// => 5.0
```

`self` が普通の引数なので、メソッドは `型.名前` でただの関数としても使えます。

```cake
let Rect: [w@Double, h@Double] { let area: { self | $w * $h } }
let rects: #((1.0, 2.0) ~ Rect, (3.0, 4.0) ~ Rect)
Rect.area ~ rects$map ~ outln
// => [2.0, 12.0]
```

### 6. null の代わりに `T?`

`T?` は `Maybe<T>` の略で、`Value[…]` か `Null` のどちらかです。Java の `Optional` と違い、標準ライブラリの全体で使われていて、専用の演算子があります。

```java
Optional<Integer> half(int n) {
    return n % 2 == 0 ? Optional.of(n / 2) : Optional.empty();
}

void main() {
    System.out.println(half(5).orElse(-1));   // -1
}
```

```cake
let half@Int -> Int?: { n | n % 2 = 0 ~ if { n / 2 } }   // else がなければ Maybe.Null

(8 ~ half ? -1) ~ outln        // ? は、値がないときに右の値を使う
// => 4
(5 ~ half ? -1) ~ outln
// => -1

// 失敗しうる変換や検索も、例外ではなく T? を返す
("12" ~ tryInt ? 0) ~ outln
// => 12
("abc" ~ tryInt ? 0) ~ outln
// => 0
(#(3, 1, 2)$max ? 0) ~ outln
// => 3
```

中身を取り出さずに使うと、実行する前に型エラーになります。

```cake-error
let xs: #(3, 1, 2)
xs$max + 1 ~ outln        // xs$max は Int? なので、足せない
```

### 7. enum とパターンマッチ

Java の `sealed interface` と `record` の組を、1 つの宣言で書けます。

```java
sealed interface Shape {
    record Circle(double r) implements Shape {}
    record Rect(double w, double h) implements Shape {}
    record Dot() implements Shape {}
}

static double area(Shape s) {
    return switch (s) {
        case Shape.Circle(var r) -> 3.14 * r * r;
        case Shape.Rect(var w, var h) -> w * h;
        case Shape.Dot() -> 0.0;
    };
}
```

```cake
let Shape: enum {
    Circle[r@Double]
    Rect[w@Double, h@Double]
    Dot
}

// match は、値を受け取る関数になる
let area@Shape -> Double: match {
    Circle[r] => 3.14 * r * r
    Rect[w, h] => w * h
    Dot => 0.0
}

let shapes: #(1.0 ~ Shape.Circle, (2.0, 3.0) ~ Shape.Rect, Shape.Dot)
area ~ shapes$map ~ outln
// => [3.14, 6.0, 0.0]
```

型引数も持てます。型の変数には `!` を付けます。

```cake
let Tree<T!>: enum { Leaf; Node[left@Tree<T!>, value@T!, right@Tree<T!>] }

let nodes@Tree<T!> -> Int: match {
    Leaf => 0
    Node[l, _, r] => (l ~ nodes) + 1 + (r ~ nodes)
}

let leaf: (Tree.Leaf, "a", Tree.Leaf) ~ Tree.Node
(leaf, "b", Tree.Leaf) ~ Tree.Node ~ nodes ~ outln
// => 2
```

本体には、すべてのバリアントに共通のメンバーと、trait や Java の interface の実装も書けます。値のない `let` は、バリアントごとに `impl let` で実装します。

```cake
let Animal: enum {
    Dog[name@String] { impl let cry: { self | $name + ": ワン" } }
    Cat {
        impl let cry: { self | "ニャー" }
        impl let loud: { self | super$loud + "!!" }   // 既定のメンバーを上書きする
    }

    let cry@Self -> String                 // バリアントが実装する。忘れると型エラー
    let loud: { self | self$cry + "!" }    // 共通の既定のメンバー
    @java.lang.Runnable { impl let run: { self | self$loud ~ outln } }
}

let pets: #("ポチ" ~ Animal.Dog, Animal.Cat)
pets ~ for { p | p$run }
// => ポチ: ワン!
// => ニャー!!!
```

### 8. trait

Java の interface にあたります。既定の実装を持て、実装する側は `impl` と明示します。

```cake
let Named: trait {
    let name@Self -> String
    let hello: { self | "こんにちは、" + self$name }   // 既定の実装
}

let Dog: [id@Int] {
    @Named { impl let name: { self | "犬" + $id } }
}

(7 ~ Dog)$hello ~ outln
// => こんにちは、犬7
```

型引数のある trait も書けます。

```cake
let Box<T!>: trait { let get@Self -> T! }
let IntBox: [n@Int] { @Box<Int> { impl let get: { self | $n } } }

let plusOne@Box<Int> -> Int: { b | b$get + 1 }
(3 ~ IntBox) ~ plusOne ~ outln
// => 4
```

### 9. 演算子を自分の型に付ける

Java では `a.add(b).multiply(c)` と書くところを、`+` や `*` で書けます。

```cake
let Vec: [x@Double, y@Double] {
    @Add { impl let add: { o, self | ($x + o$x, $y + o$y) ~ Self } }
    @Neg { impl let neg: { self | (-$x, -$y) ~ Self } }
    @Scale { impl let scale: { k, self | ($x * k, $y * k) ~ Self } }
    @Show { impl let show: { self | "(" + $x + ", " + $y + ")" } }
}

let v: (1.0, 2.0) ~ Vec
v + v * 2 ~ outln
// => (3.0, 6.0)
-v ~ outln
// => (-1.0, -2.0)
```

比べ方は `Eq`、ハッシュは `Hash` で決めます。`Eq` は Java の `equals`、`Hash` は `hashCode` にもなるので、`HashMap` のキーにも使えます。`@AutoHash` と書けば、ハッシュはコンパイラが作ります。`Eq` だけで `Hash` がないと警告が出ます。

```cake
let Ratio: [n@Int, d@Int] {
    @Eq { impl let eq: { o, self | $n * o$d = o$n * $d } }
    @Hash { impl let hash: { self | ($n * 1.0 / $d)$hashCode } }
}
((1, 2) ~ Ratio) = ((2, 4) ~ Ratio) ~ outln
// => true
#((1, 2) ~ Ratio, (2, 4) ~ Ratio, (1, 3) ~ Ratio)$distinct$size ~ outln
// => 2
```

### 10. 継承

親のコンストラクタに渡す値を、宣言の中に書きます。親のフィールドもそのまま使えます。上書きには `impl` が必要で、書き忘れるとエラーになります（Java の `@Override` は省略できます）。

```java
class Animal {
    final String name;
    Animal(String name) { this.name = name; }
    String hello() { return "私は" + name; }
}
class Dog extends Animal {
    final int age;
    Dog(String name, int age) { super(name); this.age = age; }
    @Override String hello() { return super.hello() + "、" + age + "歳"; }
}
```

```cake
let Animal: [name@String] {
    let hello: { self | "私は" + $name }
}
let Dog: [name@String, age@Int] <- Animal[name] {
    impl let hello: { self | super$hello + "、" + $age + "歳" }
}

let greet@Animal -> Unit: { a | a$hello ~ outln }
("ポチ", 3) ~ Dog ~ greet
// => 私はポチ、3歳
```

### 11. Seq と遅延評価

`Seq` は変更できない列です。`map` や `filter` は遅延評価で、Java の `Stream` と違って何度でも使えます。使うたびに計算し直すので、結果を固定したいときは `~ collect` を付けます。

```cake
let words: #("apple", "fig", "kiwi")     // Seq<String> と推論される
let lens: words$map { w | w$length }     // Seq<Int>

lens ~ outln
// => [5, 3, 4]
lens$sum ~ outln                         // もう一度使ってよい
// => 12
words#1 ~ outln                          // 要素の取り出し
// => fig
```

要素の型が違うものを足すと、型エラーになります。

```cake-error
#(1, 2) + "a" ~ outln
```

### 12. 型ごとの実装

同じ名前の関数を、型ごとに書けます。変数の注釈ではなく値の実際の型で、いちばん具体的なものを選びます。コンパイル時に決まらなければ、実行時に選びます。どれも同じくらい合って決められないときは、エラーになります。Java のオーバーロードは、いつもコンパイル時の型だけで決まります。

```cake
let kind<Int>: { v | "整数" }
let kind<String>: { v | "文字列" }
let kind<_>: { v | "その他" }

1 ~ kind ~ outln
// => 整数
let dynamic@_ -> _: { v | v ~ kind }     // _ は動的な型
"a" ~ dynamic ~ outln
// => 文字列
```

### 13. 行列の記法

行列は、記法とパターンマッチの両方に対応しています。

```cake
use `matrix`

let det@Matrix -> Double: match {
    [| a |] => a
    [| a, b; c, d |] => a * d - b * c
    [| n x n |] => 0.0                   // 正方行列（同じ名前は、等しいときだけ合う）
    [| r x c |] => panic { "正方行列ではありません: " + r + "x" + c }
}

let m: [| 1, 2; 3, 4 |]                  // 行は ; で区切る
m ~ det ~ outln
// => -2.0
m * m = [| 7, 10; 15, 22 |] ~ outln
// => true
```

## Java と一緒に使う

### Cake から Java を使う

`use` で取り込んだ Java のクラスは、Cake の型と同じように使えます。

```cake
use java.awt.Color
use java.time.LocalDate

((255, 0, 16) ~ Color)$getBlue ~ outln
// => 16
(2024, 2, 28) ~ LocalDate.of ~ outln
// => 2024-02-28
```

Java の interface の実装も、クラスの継承もできます。

```cake
let Task: [name@String] {
    @java.lang.Runnable { impl let run: { self | $name + " を実行" ~ outln } }
}
let th: ("仕事" ~ Task) ~ java.lang.Thread
th$run
// => 仕事 を実行

let Bag: [label@String] <- java.util.ArrayList[] {
    let show: { self | $label + ": " + self$size + " 個" }
}
("袋" ~ Bag)$show ~ outln
// => 袋: 0 個
```

### Java から Cake を使う

次の `shop.cake` を jar に書き出します。

```cake-lib
let Item: [name@String, cost@Int] {
    let discount@Int -> Self -> Int: { percent, self | $cost - $cost * percent / 100 }
}
let Shape: enum { Circle[r@Double]; Empty }
let find@String -> Seq<Item> -> Item?: { n, xs | xs$find { x | x$name = n } }
let add@Int -> Int -> Int: { a, b | a + b }

namespace Util {
    let Point: [x@Int, y@Int]
    let half@Double -> Double: { x | x / 2.0 }
}
```

```powershell
.\gradlew.bat -q -I docs/cake-dev.init.gradle.kts cake --args="jar shop.cake shop.jar com.example.shop"
```

Java からは、普通のクラスに見えます。

```java-lib
import com.example.shop.*;
import com.example.shop.util.*;
import java.util.*;

public class Main {
    public static void main(String[] args) {
        Item tea = new Item("tea", 100);
        System.out.println(tea.name() + " " + tea.discount(10));      // tea 90
        System.out.println(Shop.add(1, 2));                           // 3

        Optional<Item> found = Shop.find("tea", List.of(tea));
        System.out.println(found.isPresent());                        // true

        Shape s = new Shape.Circle(2);
        if (s instanceof Shape.Circle c) System.out.println(c.r());   // 2.0

        System.out.println(new Point(3, 4).y() + " " + Util.half(3)); // 4 1.5
    }
}
```

| Cake | Java |
|---|---|
| ファイル直下の関数と変数 | ファイル名のクラスの static メソッド |
| レコード、継承 | クラス、サブクラス |
| trait | interface |
| enum | sealed interface と、入れ子のクラス |
| `namespace Util` | パッケージ `….util`（関数と変数は、その中の `Util` クラス） |
| `Seq<T>`、`T?`、`A -> B` | `List<T>`、`Optional<T>`、`Function<A, B>` |
| 型引数 `T!` | ジェネリクス |

## 標準ライブラリ

ほとんどが Cake で書かれています（[src/main/resources](src/main/resources)）。`prelude` と `list` は自動で読み込まれ、ほかは ``use `名前` `` で読み込みます。

| ライブラリ | 内容 |
|---|---|
| `prelude`、`list` | 基本の関数、ファイルの読み書き、`Seq` の関数 |
| `operators` | 演算子の trait（`@Add` などと書けば自動で読み込まれる） |
| `dataframe` | 表形式のデータ、CSV の読み込み |
| `chart` | グラフの描画 |
| `stats` | 統計量、確率分布、単回帰と重回帰 |
| `matrix` | 行列、連立方程式、LU / QR / コレスキー / 特異値分解、対称行列の固有値 |
| `swing` | 画面の部品 |
| `game` | 2D ゲーム（場面、キー入力、描画、音） |

```cake
use `stats`

let xs: #(1.0, 2.0, 3.0, 4.0)
let ys: #(3.0, 5.0, 7.0, 9.0)
let model: (xs, ys) ~ Stats.regress      // y = 2x + 1
let y: 10.0 ~ model$predict
((y - 21.0) ~ java.lang.Math.abs) < 0.000001 ~ outln
// => true
```

### Cake Studio

Cake で書いた、小さな統計アプリです。ソースの編集、コンソール、グラフの 3 つの画面があります。ソースは [apps/studio](apps/studio) にあります。

```powershell
.\gradlew.bat -q -I docs/cake-dev.init.gradle.kts cake --args="run apps/studio/main.cake"
```

### Cake Pon Pon

`game` ライブラリで書いた対戦ゲームです。1 人（強さは 3 段階）でも、2 人でも遊べます。場面は値を書き換えず、`update` で「次の場面」を返します。ソースは [apps/ponpon](apps/ponpon) にあります。

```powershell
.\gradlew.bat -q -I docs/cake-dev.init.gradle.kts cake --args="run apps/ponpon/main.cake"
```

## 今の制限

- 開発中の言語で、書き方や動きは変わることがあります。
- 書き出した jar の実行にも、Java 24 以上が必要です。
- 書き出した jar には、Cake のソースも入ります。
- Cake の trait を、Java のクラスで実装することはできません。

- 型を書いていない引数の型が決まらないと、型エラーになることがあります。そのときは `@Int -> Int` のように書いてください。
- エラーメッセージは日本語だけです。

## 開発

```powershell
.\gradlew.bat build
.\gradlew.bat -q -I docs/cake-dev.init.gradle.kts parity
.\gradlew.bat -q -I docs/cake-dev.init.gradle.kts javaapi
```

- `parity` は、[cake-tests](cake-tests) のすべてのプログラムをインタプリタとコンパイル版で実行し、結果が同じかを比べます。最後の行が `不一致 0` なら合格です。
- `javaapi` は、[java-tests](java-tests) の Cake を jar に書き出し、Java から使って出力を比べます。

## ライセンス

Copyright (C) 2026 Green-Cake

[GNU Affero General Public License v3.0](LICENSE)（AGPL-3.0）で公開しています。
