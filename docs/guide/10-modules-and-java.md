# 10. モジュールと Java

前: [型](09-types.md) ・ [目次](../../README.md#文法ガイド) ・ 次: [文法の一覧](11-syntax.md)

## namespace

関連する宣言をまとめて、名前を付けます。Java の `package` と、static メソッドだけのクラスの、両方の役目をします。

```java
final class Geo {
    private Geo() {}
    static final double PI = 3.0;
    static double area(double r) { return r * r * PI; }
}

void main() {
    System.out.println(Geo.area(2));   // => 12.0
}
```

```cake
namespace Geo {
    let pi: 3.0
    let area@Double -> Double: { r | r * r * pi }
}
2.0 ~ Geo.area ~ outln
// => 12.0

namespace Geo {                       // 同じ名前なら、中身を足していく
    let twice@Double -> Double: { x | x * 2 }
}
Geo.pi ~ Geo.twice ~ outln
// => 6.0
```

- `namespace A.B { … }` のように、入れ子を 1 行で書けます。
- 中身は、最初に使ったときに初期化されます。
- 型と同じ名前にすると、[その型にメンバーを足せます](04-records.md#後からメンバーを足す)。
- 型の本体の中にも書けます。中のものは `型.名前空間.名前` で使います。
- `private` はありません。

```cake
let Circle: [r@Double] {
    namespace Unit1 { let radius: 1.0 }
}
Circle.Unit1.radius ~ outln
// => 1.0
```

## ほかの .cake ファイルを使う

パスをバッククォートで囲んで `use` します。拡張子は省けます。まず[標準ライブラリ](../../README.md#標準ライブラリ)から探し、なければ、書いたファイルのある場所から探します。自分のファイルが標準ライブラリと同じ名前（`text.cake` など）のときは、``use `./text` `` のように `./` を付けると、自分のファイルを読みます。

`lib/geometry.cake`:

```cake-file
// lib/geometry.cake
let square@Int -> Int: { n | n * n }
namespace Geometry {
    let cube@Int -> Int: { n | n * n * n }
}
```

```cake
use `lib/geometry`

7 ~ square ~ outln
// => 49
3 ~ Geometry.cube ~ outln
// => 27
```

Java の `import` は名前を短くするだけですが、Cake の `use` は、ファイルを読み込んで、直下の宣言をすべて使えるようにします。名前がぶつかりやすいので、ライブラリでは `namespace` に入れておくのがおすすめです。同じファイルを 2 回 `use` しても、読み込むのは 1 回です。

## Java のクラスを使う

```java
import java.time.LocalDate;
import java.awt.*;

void main() {
    System.out.println(new Color(255, 0, 16).getBlue());   // => 16
    System.out.println(LocalDate.of(2024, 2, 28));         // => 2024-02-28
}
```

```cake
use java.time.LocalDate
use java.awt.*

((255, 0, 16) ~ Color)$getBlue ~ outln
// => 16
(2024, 2, 28) ~ LocalDate.of ~ outln
// => 2024-02-28
```

| | Java | Cake |
|---|---|---|
| 取り込み | `import java.awt.Color;` | `use java.awt.Color` |
| まとめて取り込み | `import java.awt.*;` | `use java.awt.*` |
| 作る | `new Color(1, 2, 3)` | `(1, 2, 3) ~ Color` |
| 引数なしで作る | `new ArrayList<>()` | `unit ~ ArrayList<>` |
| メソッド | `s.substring(1, 3)` | `(1, 3) ~ s$substring` |
| 引数のないメソッド | `s.length()` | `s$length` |
| static メソッド | `Math.max(1, 2)` | `(1, 2) ~ java.lang.Math.max` |
| static フィールド | `Color.RED` | `Color.RED` |
| 入れ子のクラス | `Map.Entry` | `Map.Entry` |
| 配列の要素 | `a[1]` | `a#1` |

- `use` を書かずに、`java.lang.Math.max` のようにパッケージから書くこともできます。`java.lang` のクラスも、`String` などの組み込みの型を除いて、自動では取り込まれません。
- `use` はブロックの中にも書けます。その中でだけ有効です。
- `import static` にあたるものはありません。

オーバーロードされたメソッドは、渡した引数の型で選ばれます。自分で選ぶときは、引数の型を `< >` に書きます。

```cake
let sb: unit ~ java.lang.StringBuilder
"a" ~ sb$append<String>
(0, "b") ~ sb$insert
sb ~ outln
// => ba
(1, 2.5) ~ java.lang.Math.max ~ outln
// => 2.5
```

[interface の実装](07-traits.md#java-の-interface)と[クラスの継承](08-inheritance.md#java-のクラスの継承)もできます。

### Java を使うときに気をつけること

- Cake の関数は、`Runnable` や `Comparator` を受け取る引数へそのまま渡せます（[くわしく](07-traits.md#関数を渡す)）。
- Java が返す `null` は、`unit` になります。
- `throws` の付いたメソッドとコンストラクタは [`Result`](05-maybe-and-seq.md#result--失敗するかもしれない値) を返します。例外を投げないと分かっているときは `$get` で取り出します。
- `throws` のないメソッドが投げた例外は、`{ … } ~ try` で受け止めます。
- Java のコレクションは、`~ seq` で Cake の列になります。

## Java から Cake を使う

`jar` モードで書き出すと、Cake の型と関数を、Java から普通のクラスとして使えます。

`shop.cake`:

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

```java-lib
import com.example.shop.*;
import com.example.shop.util.*;
import java.util.*;

public class Main {
    public static void main(String[] args) {
        Item tea = new Item("tea", 100);
        System.out.println(tea.name() + " " + tea.discount(10));      // => tea 90
        System.out.println(Shop.add(1, 2));                           // => 3

        Optional<Item> found = Shop.find("tea", List.of(tea));
        System.out.println(found.isPresent());                        // => true

        Shape s = new Shape.Circle(2);
        if (s instanceof Shape.Circle c) System.out.println(c.r());   // => 2.0

        System.out.println(new Point(3, 4).y() + " " + Util.half(3)); // => 4 1.5
    }
}
```

| Cake | Java |
|---|---|
| ファイル直下の関数と変数 | ファイル名のクラスの static メソッド（`Shop.add(1, 2)`） |
| レコード | クラス。`new Item("tea", 100)`、`item.name()` |
| 継承した型 | サブクラス。Java のクラスを継承した型は、`new` ではなく `Bag.create("x")` で作る |
| `self` を受け取るメンバー | インスタンスメソッド。受け取らないものは static メソッド |
| trait | interface |
| enum | sealed interface と、入れ子のクラス。フィールドのないものは `Shape.Empty()` |
| `namespace Util` | パッケージ `….util`。関数と変数は、その中の `Util` クラス |
| `Seq<T>`、`T?`、`A -> B` | `List<T>`、`Optional<T>`、`Function<A, B>` |
| `Dict<K, V>`、`Set<T>` | 変更できない `Map<K, V>`、`java.util.Set<T>` |
| 戻り値の `Result<T>` | `T` を返す。失敗なら、もとの例外を投げる（`throws Exception`） |
| 型引数 `T!` | ジェネリクス |

- パッケージを省くと、ファイル名を小文字にしたもの（`shop`）になります。
- 型の決まっていない引数や戻り値は `Object` になるので、Java から使う関数には型を書いてください。
- Java の予約語と重なる名前には `_` が付きます（`default` → `default_()`）。
- Cake の trait を、Java のクラスで実装することはできません。
