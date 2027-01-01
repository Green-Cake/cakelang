# 2. 関数

前: [基本](01-basics.md) ・ [目次](../../README.md#文法ガイド) ・ 次: [制御の流れ](03-control-flow.md)

## 関数は値

`{ 引数 | 本体 }` が関数です。Java のラムダにあたり、メソッドの宣言にも同じものを使います。最後の式が戻り値になります。

```java
static int add(int a, int b) {
    int sum = a + b;
    return sum;
}

void main() {
    System.out.println(add(1, 2));   // => 3
}
```

```cake
let add: { a, b |
    let sum: a + b
    sum                  // 最後の式が戻り値
}
(1, 2) ~ add ~ outln
// => 3
```

## 呼び出し

`値 ~ 関数` と書きます。`f(x)` という書き方はありません。

| | Java | Cake |
|---|---|---|
| 引数 1 つ | `f(x)` | `x ~ f` |
| 引数 2 つ | `f(a, b)` | `(a, b) ~ f` |
| 引数なし | `f()` | `unit ~ f` |
| 続けて呼ぶ | `h(g(f(x)))` | `x ~ f ~ g ~ h` |

引数のない関数は `{ 本体 }` と書き、`unit` を渡して呼びます。

```cake
let hello: { "hello" ~ outln }
unit ~ hello
// => hello
```

`(a, b)` は、関数に 2 つの引数を渡すための書き方で、それだけでは値になりません。組を変数に入れたいときは、[レコード](04-records.md)か `Seq` を使います。

## 型の注釈

型は `名前@型` と書きます。関数の型は `引数 -> 戻り値` で、引数が 2 つなら `A -> B -> 戻り値` です。書く場所は 2 通りあります。

```cake
// 関数の型をまとめて書く
let repeatText@String -> Int -> String: { s, n | n ~ s$repeat }

// 引数ごとに書く。戻り値は推論される
let area: { w@Double, h@Double | w * h }

("ab", 3) ~ repeatText ~ outln
// => ababab
(2.0, 1.5) ~ area ~ outln
// => 3.0
```

使われ方から決まるときは、型を省けます。引数の名前を省いて [`it`](#暗黙の引数-it) を使うときなど、決まらないときは、型を書くように求めるエラーになります。

```cake-error
let twice: { it * 2 }
3 ~ twice ~ outln          // let twice@Int -> Int: … と書く
// の型が決まりません
// 型注釈を書いてください
```

型が合わない引数は、実行する前にエラーになります。

```cake-error
let inc@Int -> Int: { n | n + 1 }
"a" ~ inc ~ outln
// 型が合いません（期待: Int、実際: String）
```

## 暗黙の引数 `it`

引数の宣言を省くと、その引数は `it` になります。

```cake
let square@Int -> Int: { it * it }
7 ~ square ~ outln
// => 49
```

`it` が指すのは、**いちばん内側の、引数を書いていないブロック**の引数です。`if` に渡すブロックも関数なので、その中の `it` は外側の `it` とは別のものになります。入れ子にするときは、引数に名前を付けてください。

## 途中までの適用

関数は引数を 1 つずつ受け取ります。途中まで渡すと、残りを待つ関数になります。

```java
import java.util.function.*;

void main() {
    IntBinaryOperator sub = (a, b) -> a - b;
    IntUnaryOperator from10 = b -> sub.applyAsInt(10, b);
    IntUnaryOperator minus1 = a -> sub.applyAsInt(a, 1);
    System.out.println(from10.applyAsInt(3));   // => 7
    System.out.println(minus1.applyAsInt(10));  // => 9
}
```

```cake
let sub: { a, b | a - b }

let from10: 10 ~ sub           // 先頭から渡す
3 ~ from10 ~ outln
// => 7

let minus1: (_, 1) ~ sub       // _ のところを後で渡す
10 ~ minus1 ~ outln
// => 9
```

引数を並べる順は、「先に決まるもの」を前にすると使いやすくなります。Cake のメソッドが `self` を最後に受け取るのも、このためです。

## ブロックを渡す

関数のすぐ後ろに `{ … }` を書くと、それを引数として渡します。`f { … }` は `{ … } ~ f` と同じで、`f { … } { … }` は 2 つのブロックを渡します。

`if` や `for` も、この書き方で使うただの関数です。Java なら構文でしか作れないものを、自分で作れます。

```java
static void twice(Runnable body) { body.run(); body.run(); }

void main() {
    twice(() -> System.out.println("hi"));
    // => hi
    // => hi
}
```

```cake
let twice: { body@(Unit -> Unit), u@Unit | unit ~ body; unit ~ body }
unit ~ twice { "hi" ~ outln }
// => hi
// => hi

let choose: { a@(Unit -> String), b@(Unit -> String), cond@Bool |
    cond ~ if { unit ~ a } { unit ~ b }
}
true ~ choose { "はい" } { "いいえ" } ~ outln
// => はい
```

## 引数の分解

引数の場所に `( )` を書くと、レコードを分解しながら受け取れます。

```cake
let P: [x@Int, y@Int]
let area: { (w, h) | w * h }
(3, 4) ~ P ~ area ~ outln
// => 12

#((1, 2) ~ P, (3, 4) ~ P)$map { (x, y) | x + y } ~ outln
// => [3, 7]
```

## 合成

`f & g` は、`f` の結果を `g` に渡す関数です。

```java
import java.util.function.*;

void main() {
    Function<Integer, Integer> twice = n -> n * 2;
    Function<Integer, Integer> inc = n -> n + 1;
    System.out.println(twice.andThen(inc).apply(5));   // => 11
}
```

```cake
let twice@Int -> Int: { it * 2 }
let inc@Int -> Int: { it + 1 }
let both: twice & inc
5 ~ both ~ outln
// => 11
```

呼び出しの中で合成するときは、`5 ~ (twice & inc)` のように `( )` で囲みます。

## クロージャ

外側の変数を使えます。Java のラムダと違い、`var` の変数を書き換えることもできます。

```java
import java.util.function.*;

static Supplier<Integer> counter(int start) {
    int[] c = { start };          // ラムダの中では、ローカル変数を変えられない
    return () -> ++c[0];
}

void main() {
    var next = counter(10);
    next.get();
    System.out.println(next.get());   // => 12
}
```

```cake
let counter@Int -> Unit -> Int: { start |
    var c: start
    { c: c + 1; c }
}
let next: 10 ~ counter
unit ~ next
unit ~ next ~ outln
// => 12
```

## `return`

`return 値` で、途中で関数を抜けます。`return` だけなら `unit` を返します。

**抜けるのは、引数を書いた、いちばん内側の関数です。** `if { return … }` のように引数を書かないブロックは、飛び越えます。

```cake
let sign@Int -> String: { n |
    n < 0 ~ if { return "負" }      // if のブロックを越えて、sign から戻る
    n = 0 ~ if { return "0" }
    "正"
}
#(-5, 0, 5)$map { n | n ~ sign } ~ outln
// => [負, 0, 正]
```

外側の関数へ戻る `return` は、**その場で実行する関数**に渡す `{ … }` の中にだけ書けます。組み込みでは `if`、`for`、`loop`、`repeat`、`match`、`try`、`$each`、`$any` などです。あとで呼ばれるかもしれない所に書くと、型エラーになります。そのとき、戻り先の関数はもう終わっているかもしれないからです。使うときに計算する `$map` や `$filter`、型の分からない関数、Java のメソッドにも渡せません。

```cake-error
let keep: { n | { return n } }   // 関数を返す
// 型エラー: この return は外側の関数へ戻りますが
```

Java のラムダ式の `return` は、いつもそのラムダ式から戻ります。Cake でも、引数を書いた関数の `return` はその関数から戻るだけなので、どこにでも渡せます。

ループの中での使い方は、[制御の流れ](03-control-flow.md#ループの途中で抜ける)にあります。

## `inline` の引数

自分で書いた関数に、外側へ戻る `return` を書いたブロックを渡せるようにするには、引数に `inline` を付けます。受け取った関数を、その場で実行するか、実行しないという約束です。

```cake
let unless: { inline block, cond |
    cond ~ if { unit } { unit ~ block }
}
let sign2@Int -> String: { n |
    n > 0 ~ unless { return "0 か負" }     // sign2 から戻る
    "正"
}
#(3, 0)$map { n | n ~ sign2 } ~ outln
// => [正, 0 か負]
```

型には `inline (引数の型) -> …` と書きます。trait のメソッドにも付けられます。

```cake
let eachTwice@inline (Int -> Unit) -> Seq<Int> -> Unit: { f, xs |
    xs ~ for { x | x ~ f; x ~ f }
}
#(1, 2) ~ eachTwice { x | x ~ out }
unit ~ outln
// => 1122
```

`inline` の引数にできるのは、呼ぶことと、ほかの `inline` の引数や `for` などに渡すことだけです。返す、変数に入れる、`$map` に渡すなどは、型エラーになります。

```cake-error
let later: { inline f | { unit ~ f } }
// 型エラー: inline の引数 f は、あとで呼ばれるかもしれない関数の中では使えません
```

Java には、これにあたるものがありません（Kotlin の `inline` 関数に近いものです）。`inline` を付けても、速さは変わりません。

## 再帰と、宣言の順番

関数の本体からは、後ろで宣言した関数も呼べます。

```cake
let isEven@Int -> String: { n | n = 0 ~ if { "偶数" } { (n - 1) ~ isOdd } }
let isOdd@Int -> String: { n | n = 0 ~ if { "奇数" } { (n - 1) ~ isEven } }
7 ~ isEven ~ outln
// => 奇数
```

Java と違い、最後に自分自身を呼ぶ再帰（末尾再帰）や、上の `isEven` と `isOdd` のように最後に互いを呼び合う再帰は、何回続けてもスタックを使い切りません。

```cake
let sum@Long -> Long -> Long: { n, acc |
    n = 0L ~ if { acc } { (n - 1L, acc + n) ~ sum }
}
(1000000L, 0L) ~ sum ~ outln
// => 500000500000
```

## オーバーロード

引数の型ごとに、同じ名前の関数を書けます。型は、名前の後の `< >` に書きます。`_` は、どの候補にも合わないときに使われます。

```java
static String kind(Object v) { return "その他"; }
static String kind(Integer v) { return "整数"; }

void main() {
    Object v = 1;
    System.out.println(kind(1));   // => 整数
    System.out.println(kind(v));   // => その他
}
```

```cake
let kind<Int>: { v | "整数" }
let kind<String>: { v | "文字列" }
let kind<_>: { v | "その他" }

1 ~ kind ~ outln
// => 整数
let v@_: 1               // 型を決めない変数
v ~ kind ~ outln
// => 整数
2.5 ~ kind ~ outln
// => その他
```

Java はコンパイル時の型で選ぶので、`Object` の変数に入れると別のものが呼ばれます。Cake は、いつも値の実際の型で選びます。引数が 2 つなら `let f<Int, String>: …` と書きます。Java と同じく、引数の数が違うものも並べられます。

- 型がぴったり合う候補、なければ、受け取れる候補のうちいちばん具体的なものを選びます。
- 1 つに決められないときは、エラーになります。
- `kind<Int>` と書くと、1 つの候補だけを関数の値として取り出せます。

```cake-error
let Animal: [name@String]
let Dog: [name@String] <- Animal[name]
let meet<Animal, Dog>: { a, b | "1" }
let meet<Dog, Animal>: { a, b | "2" }
let d: "ポチ" ~ Dog
(d, d) ~ meet ~ outln
// 型エラー: meet: オーバーロードの候補を1つに決められません
```
