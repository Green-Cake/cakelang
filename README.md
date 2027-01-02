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

すべての文法を Java と比べながら説明した[文法ガイド](#文法ガイド)があります。

## 目次

- [設計の考え方](#設計の考え方)
- [動かしてみる](#動かしてみる)
- [5 分で見る Cake](#5-分で見る-cake)
- [Java との違い（早見表）](#java-との違い早見表)
- [文法ガイド](#文法ガイド)
- [標準ライブラリ](#標準ライブラリ)
- [今の制限](#今の制限)
- [開発](#開発)
- [ライセンス](#ライセンス)

## 設計の考え方

**値は左から右へ流れる。** 関数の呼び出しは `f(x)` ではなく `x ~ f` と書きます。処理の順番と、読む順番が同じになります。

**構文を増やさず、関数で済ませる。** `if`、`for`、`loop` は構文ではなく、ブロックを受け取るただの関数です。自分で作った関数も、同じ見た目で使えます。

**関数は 1 つずつ引数を受け取る。** すべての関数がカリー化されていて、途中まで渡せば残りを待つ関数になります。メソッドの `self` が最後の引数なのも、途中まで渡した関数を作りやすくするためです。

**変わらないことが基本。** `let` で宣言した名前、レコードのフィールド、`Seq` は変更できません。変えたいときは、一部だけを変えたコピーを作ります。変わる変数には `var` と書きます。

**「ない」を型で表す。** Cake に `null` リテラルはありません。値がないかもしれないことは `T?` と書き、`?` や `match` で取り出します。

**型は書かなくても検査する。** 型の多くは推論され、プログラム全体を実行の前に検査します。型を決めたくないところでは `_`（動的な型）も選べます。

**JVM の上で、Java と行き来する。** レコードはクラス、trait は interface、enum は sealed interface になります。Java のライブラリはそのまま使えます。

## 動かしてみる

インストールせずに、ブラウザーの [Cake Playground](https://green-cake.github.io/cakelang/) で試せます。

手元で動かすには、Java 24 以上が必要です。[Releases](https://github.com/Green-Cake/cakelang/releases) の `cake-版.zip` を展開し、中の `bin` フォルダーを PATH に加えます。Windows、macOS、Linux で共通です。

`hello.cake` を作ります。

```cake
"Hello, Cake!" ~ outln
// => Hello, Cake!
```

```sh
cake hello.cake
```

| コマンド | 動き |
|---|---|
| `cake` | 対話モード。1 行ずつ打って、すぐに結果を見る |
| `cake ファイル`、`cake run ファイル` | 型検査をして JVM のバイトコードにコンパイルし、その場で実行する |
| `cake check ファイル` | 型検査をしてから、インタプリタで実行する |
| `cake itr ファイル` | 型検査をせずに、インタプリタで実行する |
| `cake jar ファイル 出力.jar [パッケージ]` | 単独で動く jar に書き出す。Java のライブラリとしても使える |

### 対話モード

`cake` とだけ打つと始まります。ファイルを作らずに、文法やライブラリを試せます。

```text
cake> let xs: #(3, 1, 2)
cake> xs$sort
[1, 2, 3]
cake> :type xs$sort
Seq<Int>
cake> let f: { n@Int |
  ...     n * 10
  ... }
cake> f ~ xs$map
[30, 10, 20]
```

括弧や文が途中なら、続きの行を読みます。実行の前に、いつも型検査をします。同じ名前を宣言し直すと、次の入力からは新しいものを使います（前に作った関数は、前のものを使い続けます）。

| 入力 | 動き |
|---|---|
| `:type 式` | 式を実行せずに、型を表示する |
| `:reset` | 宣言をすべて消す |
| `:help` | 使い方を表示する |
| `:quit` | 終わる |

計算が終わらないときは、Ctrl+C で計算だけを止められます。

### エディタ

IntelliJ IDEA など、JetBrains の IDE で使える[プラグイン](editors/intellij)があります。色付け、書いている途中の型エラーの表示、実行、宣言への移動、型を見た補完、型の表示ができます。

## 5 分で見る Cake

Java を知っている人向けの、短い案内です。くわしい説明は[文法ガイド](#文法ガイド)にあります。

### 呼び出しは左から右へ

```java
static int twice(int n) { return n * 2; }
static int inc(int n) { return n + 1; }

void main() {
    System.out.println(inc(twice(5)));   // => 11
}
```

```cake
let twice@Int -> Int: { n | n * 2 }
let inc@Int -> Int: { n | n + 1 }

5 ~ twice ~ inc ~ outln
// => 11
```

`:` は「名前と値を結ぶ」、`@` は「型を付ける」、`{ 引数 | 本体 }` は関数です。

### if も for も関数

```cake
let sign@Int -> String: { n | n < 0 ~ if { "負" } { "0 以上" } }
-5 ~ sign ~ outln
// => 負

1..3 ~ for { i | i * 10 ~ out; " " ~ out }
unit ~ outln
// => 10 20 30 
```

### レコード

```java
record Rect(double w, double h) {
    double area() { return w * h; }
    Rect withW(double w) { return new Rect(w, h); }
}

void main() {
    var r = new Rect(2, 3);
    System.out.println(r.area());       // => 6.0
    System.out.println(r.withW(5));     // => Rect[w=5.0, h=3.0]
}
```

```cake
let Rect: [w@Double, h@Double] {
    let area: { self | $w * $h }
}

let r: (2.0, 3.0) ~ Rect
r$area ~ outln
// => 6.0
r ~ [w: 5.0] ~ outln          // 一部を変えたコピー
// => Rect(w=5.0, h=3.0)
```

### null の代わりに T?

```cake
let half@Int -> Int?: { n | n % 2 = 0 ~ if { n / 2 } }

(8 ~ half ? -1) ~ outln       // 値がなければ -1
// => 4
(5 ~ half ? -1) ~ outln
// => -1
```

取り出さずに使うと、実行する前に型エラーになります。

### 例外の代わりに Result

```cake
let ratio@Int -> Int -> Result<Int>: { a, b | a / b }    // 中で起きた例外は Error になる

((6, 2) ~ ratio ? 0) ~ outln
// => 3
(6, 0) ~ ratio ~ match { Value[v] => v ~ str; Error[e] => "失敗: " + e$getMessage } ~ outln
// => 失敗: / by zero
({ 1 / 0 } ~ try ? -1) ~ outln                           // その場で受け止める
// => -1
```

### enum とパターンマッチ

```java
sealed interface Shape {
    record Circle(double r) implements Shape {}
    record Rect(double w, double h) implements Shape {}
}

static double area(Shape s) {
    return switch (s) {
        case Shape.Circle(var r) -> 3.0 * r * r;
        case Shape.Rect(var w, var h) -> w * h;
    };
}

void main() {
    System.out.println(area(new Shape.Circle(2)));   // => 12.0
}
```

```cake
let Shape: enum {
    Circle[r@Double]
    Rect[w@Double, h@Double]
}

let area@Shape -> Double: match {
    Circle[r] => 3.0 * r * r
    Rect[w, h] => w * h
}
2.0 ~ Shape.Circle ~ area ~ outln
// => 12.0
```

### trait と演算子

```cake
let Named: trait {
    let name@Self -> String
    let hello: { self | "こんにちは、" + self$name }   // 既定の実装
}

let Vec: [x@Int, y@Int] {
    @Named { impl let name: { self | "ベクトル" } }
    @Add { impl let add: { o, self | ($x + o$x, $y + o$y) ~ Self } }
}

let v: (1, 2) ~ Vec
v + v ~ outln
// => Vec(x=2, y=4)
v$hello ~ outln
// => こんにちは、ベクトル
```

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
| キーと値の表 | `Map.of("a", 1)`、`m.get("a")` | `#("a": 1)`、`m#"a"` |
| データのクラス | `record P(int x) {}` | `let P: [x@Int]` |
| 値を作る | `new P(1)` | `1 ~ P` |
| 一部を変えたコピー | 自分で書く | `p ~ [x: 2]` |
| 値がないこと | `null`、`Optional<T>` | `T?`（`Maybe<T>`） |
| interface | `interface` / `implements` | `trait` / `@Trait { impl let … }` |
| ラムダを Java に渡す | `words.sort((a, b) -> …)` | `{ a, b \| … } ~ words$sort` |
| 大小の比較 | `Comparable` と `compareTo` | `@Ord` と、`a < b` |
| 直和型 | `sealed interface` と `record` | `enum` |
| 値の形で分ける | `case Person(var n, var a) when a < 18` | `Person[n, a] \| a < 18 =>` |
| 継承 | `class T extends U` | `let T: [...] <- U[...]` |
| 演算子の定義 | できない | `@Add`、`@Mul` などの trait |
| 型引数の宣言 | `<T> T id(T x)` | `let id@T! -> T!` |
| 例外を受け止める | `try` / `catch` | `{ … } ~ try`、戻り値の型 `Result<T>` |
| 検査例外 | ある | ない。`throws` の付いた Java のメソッドは `Result<T>` を返す |
| 文の終わり | `;` | 改行 |

## 文法ガイド

Cake のすべての文法を、同じことをする Java のコードと並べて説明しています。上から順に読めますが、必要な章だけを読んでもかまいません。

| 章 | 内容 |
|---|---|
| [1. 基本](docs/guide/01-basics.md) | 文と改行、リテラル、変数、分解、演算子と優先順位、数の型 |
| [2. 関数](docs/guide/02-functions.md) | 呼び出し、`it`、途中までの適用、ブロック、合成、`return`、再帰、オーバーロード |
| [3. 制御の流れ](docs/guide/03-control-flow.md) | `if`、`for`、範囲、`loop`、途中で抜ける方法、エラー |
| [4. レコード](docs/guide/04-records.md) | 宣言、コピー、メソッドと `self`、静的なメンバー、後から足すメンバー |
| [5. T? と Seq](docs/guide/05-maybe-and-seq.md) | `null` の代わり、失敗を表す `Result`、列と遅延評価、`Dict` と `Set` |
| [6. enum と match](docs/guide/06-enum-and-match.md) | バリアント、パターンの種類と条件、網羅の検査、共通のメンバー |
| [7. trait と演算子](docs/guide/07-traits.md) | trait、Java の interface、演算子の定義、`Eq`、`Hash`、`Ord` |
| [8. 継承](docs/guide/08-inheritance.md) | `<-`、上書き、`super`、Java のクラスの継承 |
| [9. 型](docs/guide/09-types.md) | 型の書き方、推論、型引数、動的な型、`is` |
| [10. モジュールと Java](docs/guide/10-modules-and-java.md) | `namespace`、`use`、Java との行き来 |
| [11. 文法の一覧](docs/guide/11-syntax.md) | 全構文の早見表、Java にあって Cake にないもの |
| [12. 文字列、JSON、通信、ファイル、日時](docs/guide/12-libraries.md) | `text`、`json`、`http`、`file`、`time` の使い方 |

## 標準ライブラリ

ほとんどが Cake で書かれています（[src/main/resources](src/main/resources)）。`prelude` と `list` は自動で読み込まれ、ほかは ``use `名前` `` で読み込みます。

| ライブラリ | 内容 |
|---|---|
| `prelude`、`list` | 基本の関数、ファイルの読み書き、`Seq` の関数 |
| `dict` | 変えられない表 `Dict` と集合 `Set`（使えば自動で読み込まれる） |
| `operators` | 演算子の trait（`@Add` などと書けば自動で読み込まれる） |
| `text` | 文字列の分割と桁そろえ、数の書式、表、正規表現 |
| `json` | JSON の読み書き、レコードとの変換 |
| `http` | HTTP の通信（送るほう） |
| `file` | ファイルとフォルダーの読み書き、一覧 |
| `time` | 日付と時刻、その計算 |
| `dataframe` | 表形式のデータ、CSV の読み込み |
| `chart` | グラフの描画 |
| `stats` | 統計量、確率分布、単回帰と重回帰 |
| `math` | 定数、丸め、三角関数、`clamp`、最大公約数や素数など |
| `random` | 種を指定できる乱数、正規分布、並べ替え、列からの抽出 |
| `matrix` | 行列、連立方程式、LU / QR / コレスキー / 特異値分解、対称行列の固有値 |
| `swing` | 画面の部品 |
| `game` | 2D ゲーム（場面、キー入力、描画、音） |

```cake
use `stats`
use `math`

let xs: #(1.0, 2.0, 3.0, 4.0)
let ys: #(3.0, 5.0, 7.0, 9.0)
let model: (xs, ys) ~ Stats.regress      // y = 2x + 1
let y: 10.0 ~ model$predict
(y, 21.0) ~ Math.near ~ outln
// => true
```

### Cake Studio

Cake で書いた、小さな統計アプリです。ソースの編集、コンソール、グラフの 3 つの画面があります。ソースは [apps/studio](apps/studio) にあります。

```powershell
cake apps/studio/main.cake
```

### Cake Pon Pon

`game` ライブラリで書いた対戦ゲームです。1 人（強さは 3 段階）でも、2 人でも遊べます。場面は値を書き換えず、`update` で「次の場面」を返します。ソースは [apps/ponpon](apps/ponpon) にあります。

```powershell
cake apps/ponpon/main.cake
```

## 今の制限

- 開発中の言語で、書き方や動きは変わることがあります。
- 書き出した jar の実行にも、Java 24 以上が必要です。
- 書き出した jar には、Cake のソースも入ります。
- `Result` が受け止めるのは例外と `panic` です。メモリ不足やスタックあふれなど、Java の `Error` は受け止めません。
- メソッド（`obj$m`）どうしが末尾で呼び合う再帰は、深く続けるとスタックを使い切ります。
- Cake の trait を、Java のクラスで実装することはできません。
- 型を書いていない引数の型が決まらないと、型エラーになることがあります。そのときは `@Int -> Int` のように書いてください。
- エラーメッセージは日本語だけです。

## 開発

```powershell
.\gradlew.bat build
.\gradlew.bat -q -I docs/cake-dev.init.gradle.kts parity
.\gradlew.bat -q -I docs/cake-dev.init.gradle.kts javaapi
```

- ソースから直接 Cake を動かすには、`.\gradlew.bat -q -I docs/cake-dev.init.gradle.kts cake --args="run hello.cake"` とします（macOS と Linux では `sh gradlew`）。
- `parity` は、[cake-tests](cake-tests) のすべてのプログラムをインタプリタとコンパイル版で実行し、結果が同じかを比べます。最後の行が `不一致 0` なら合格です。
- IntelliJ のプラグインは [editors/intellij](editors/intellij) にあります。処理系とは別のビルドで、`src/main` のソースをそのまま使います。
- ブラウザーで試すページは [playground](playground) にあります。`gradlew playground` で、処理系の jar と合わせて `build/playground` に書き出します。`master` にプッシュすると、GitHub Actions が GitHub Pages に公開します。処理系は、ブラウザー用の JVM の [CheerpJ](https://cheerpj.com/) で動きます。
- `javaapi` は、[java-tests](java-tests) の Cake を jar に書き出し、Java から使って出力を比べます。
- プッシュとプルリクエストのたびに、GitHub Actions が `parity` と `javaapi` を実行し、不一致があれば失敗にします（[tests.yml](.github/workflows/tests.yml)）。手元でも `-Pstrict` を付けると、不一致があれば失敗で終わります。
- 配布する `cake-版.zip` は、`gradlew dist` で `build/dist` に書き出します。[gradle.properties](gradle.properties) の版と同じ番号のタグ（`v0.3.0` など）をプッシュすると、GitHub Actions がプラグインの zip と合わせて、Releases に下書きを作ります（[release.yml](.github/workflows/release.yml)）。

## ライセンス

Copyright (C) 2026 Green-Cake

[GNU Affero General Public License v3.0](LICENSE)（AGPL-3.0）で公開しています。
