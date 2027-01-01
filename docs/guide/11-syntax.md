# 11. 文法の一覧

前: [モジュールと Java](10-modules-and-java.md) ・ 次: [文字列、JSON、通信](12-libraries.md) ・ [目次](../../README.md#文法ガイド)

すべての構文を短くまとめたものです。くわしい説明は、リンク先の章にあります。

## 文

| 構文 | 意味 | 章 |
|---|---|---|
| `let 名前: 式`、`let 名前@型: 式` | 変えられない変数 | [基本](01-basics.md#変数) |
| `var 名前: 式`、`var 名前@型: 式` | 変えられる変数 | [基本](01-basics.md#変数) |
| `名前: 式` | 代入 | [基本](01-basics.md#変数) |
| `let (a, b): 式`、`let (a, _rest): 式`、`let (a, _mid, z): 式` | 分解（`var` も可） | [基本](01-basics.md#分解) |
| `let Maybe.Value[x]: 式`、`let #(a, _rest): 式`、`let [\| a, b \|]: 式` | パターンで受け取る | [enum と match](06-enum-and-match.md#let-で受け取る) |
| `let f<Int>: 式`、`let f<A, B>: 式` | オーバーロード | [関数](02-functions.md#オーバーロード) |
| `let f<T!>@T! -> T!: 式` | 型引数の宣言（省略可） | [型](09-types.md#型引数) |
| `return`、`return 式` | 関数から戻る | [関数](02-functions.md#return) |
| ``use `パス` `` | `.cake` ファイルの読み込み | [モジュールと Java](10-modules-and-java.md#ほかの-cake-ファイルを使う) |
| `use java.awt.Color`、`use java.awt.*` | Java のクラスの取り込み | [モジュールと Java](10-modules-and-java.md#java-のクラスを使う) |
| `namespace A { … }`、`namespace A.B { … }` | 名前空間 | [モジュールと Java](10-modules-and-java.md#namespace) |

これらは文の先頭でだけ使えます。式の途中には書けません。

## 式

| 構文 | 意味 | 章 |
|---|---|---|
| `1` `1L` `1.5` `1.5f` `"文字列"` `true` `false` `unit` | リテラル | [基本](01-basics.md#リテラル) |
| `#(a, b)` | 列 | [T? と Seq](05-maybe-and-seq.md#seq--変えられない列) |
| `#(キー: 値, …)` | 変えられない表（`Dict`） | [T? と Seq](05-maybe-and-seq.md#dict-と-set) |
| `[\| a, b; c, d \|]` | 行列（`matrix` が必要） | [enum と match](06-enum-and-match.md#行列のパターン) |
| `{ 本体 }`、`{ a, b \| 本体 }`、`{ a@型 \| 本体 }` | 関数 | [関数](02-functions.md) |
| `{ (a, b) \| 本体 }` | 引数を分解する関数 | [関数](02-functions.md#引数の分解) |
| `x ~ f`、`(x, y) ~ f` | 呼び出し | [関数](02-functions.md#呼び出し) |
| `(_, y) ~ f` | 途中までの適用 | [関数](02-functions.md#途中までの適用) |
| `f { … } { … }` | ブロックを渡す | [関数](02-functions.md#ブロックを渡す) |
| `f & g` | 合成 | [関数](02-functions.md#合成) |
| `f<Int>` | オーバーロードの候補を取り出す | [関数](02-functions.md#オーバーロード) |
| `map!` | いちばん外側の名前（隠されていても使える） | [基本](01-basics.md#スコープ) |
| `x$m`、`$m` | 値のメンバー。左を省くと `self` か `it` | [レコード](04-records.md#メソッド) |
| `T.m` | 型や namespace のメンバー | [レコード](04-records.md#静的なメンバー) |
| `x$m<String>` | 引数の型で Java のメソッドを選ぶ | [モジュールと Java](10-modules-and-java.md#java-のクラスを使う) |
| `super$m`、`(x, super) ~ Super.m` | 親の実装 | [継承](08-inheritance.md#super) |
| `[a: 式, b$c: 式]`、`T[a: 式]` | 一部を変えるコピー | [レコード](04-records.md#一部を変えたコピー) |
| `xs#i` | 要素の取り出し | [T? と Seq](05-maybe-and-seq.md#seq--変えられない列) |
| `a..b`、`a..<b` | 範囲 | [制御の流れ](03-control-flow.md#for-と範囲) |
| `a ? b` | 値がないか、失敗なら `b` | [T? と Seq](05-maybe-and-seq.md) |
| `{ inline f \| … }` | その場で実行する関数を受け取る引数 | [関数](02-functions.md#inline-の引数) |
| `match { パターン => 式 }` | パターンで分ける関数 | [enum と match](06-enum-and-match.md#match) |
| `match { パターン \| 条件 => 式 }` | 条件の付いた枝 | [enum と match](06-enum-and-match.md#条件を付ける) |
| `java.lang.Math`、`` `java.lang.Math` `` | Java のクラス | [モジュールと Java](10-modules-and-java.md#java-のクラスを使う) |

## 型の宣言

いずれも `let 名前: …` の右側に書きます。

| 構文 | 意味 | 章 |
|---|---|---|
| `[a@型, b@型] { メンバー }` | レコード | [レコード](04-records.md) |
| `[a@型] <- 親[式] { … }`、`[] <- 親[式]` | 継承 | [継承](08-inheritance.md) |
| `[impl<Trait> a@型]` | フィールドで trait を実装 | [trait](07-traits.md#値のメンバーとフィールドでの実装) |
| `enum { A[a@型]; B; let … }` | enum | [enum と match](06-enum-and-match.md) |
| `trait { let m@型; let n: 式 }` | trait | [trait](07-traits.md) |

本体の中に書けるもの:

| 構文 | 意味 | 章 |
|---|---|---|
| `let m: { self \| … }` | メソッド | [レコード](04-records.md#メソッド) |
| `let m: 式` | 静的なメンバー | [レコード](04-records.md#静的なメンバー) |
| `let m@型` | 実装が必要なメンバー（trait と enum だけ） | [trait](07-traits.md) |
| `@Trait { impl let m: 式 }`、`@Box<Int> { … }` | trait や interface の実装 | [trait](07-traits.md) |
| `impl let m: 式` | 親や enum のメンバーの上書き、実装 | [継承](08-inheritance.md#上書き) |
| `namespace A { … }` | 型の中の名前空間（レコード） | [モジュールと Java](10-modules-and-java.md#namespace) |
| `@AutoHash` | ハッシュを自動で作る | [trait](07-traits.md#eqhashautohash) |

## 型

`Int`、`T?`、`A -> B`、`Box<Int>`、`T!`、`_`、`Self`、`(A -> B)?` など。[型の書き方](09-types.md#型の書き方)に一覧があります。

## Java にあって Cake にないもの

| Java | 代わりに使うもの |
|---|---|
| `f(x)` | `x ~ f` |
| `null` | [`T?`](05-maybe-and-seq.md) |
| `if`、`for`、`while` の構文 | [関数の `if`、`for`、`loop`](03-control-flow.md) |
| `break` | [`return`、`$find` など](03-control-flow.md#ループの途中で抜ける) |
| `!x` | `x ~ not` |
| `+=`、`++` | `x: x + 1` |
| ビット演算子 | なし |
| `try` / `catch`、`throws` | [`{ … } ~ try` と `Result<T>`](05-maybe-and-seq.md#result--失敗するかもしれない値)。止めるだけなら [`panic`](03-control-flow.md#エラー) |
| `private` などのアクセス修飾子 | なし。すべて公開 |
| 変えられるフィールド | [変えたコピー](04-records.md#一部を変えたコピー) |
| キャスト `(T) x` | [`is` での絞り込み](09-types.md#is-と型の絞り込み) |
| アノテーション | なし（`@` は型と trait に使う） |
| 配列の記法 `int[]`、`new int[3]` | `Seq` |
| `/* … */`、Javadoc | `//` |
| `synchronized` | なし |
