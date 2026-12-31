# 4. レコード

前: [制御の流れ](03-control-flow.md) ・ [目次](../../README.md#文法ガイド) ・ 次: [T? と Seq](05-maybe-and-seq.md)

Cake で自分の型を作るときの基本は、レコードです。Java の `record` と同じく、フィールドは変えられず、比較と表示が自動で付きます。

## 宣言と値の作成

```java
record Point(int x, int y) {}

void main() {
    var p = new Point(1, 2);
    System.out.println(p);                          // => Point[x=1, y=2]
    System.out.println(p.x());                      // => 1
    System.out.println(p.equals(new Point(1, 2)));  // => true
}
```

```cake
let Point: [x@Int, y@Int]

let p: (1, 2) ~ Point          // new はいらない。型も関数として呼ぶ
p ~ outln
// => Point(x=1, y=2)
p$x ~ outln                    // フィールドは $ で読む
// => 1
p = ((1, 2) ~ Point) ~ outln
// => true
```

型も関数なので、途中まで渡したり、`$map` に渡したりできます。

```cake
let Point: [x@Int, y@Int]
let onAxis: 0 ~ Point              // x だけを決めた関数
onAxis ~ #(1, 2)$map ~ outln
// => [Point(x=0, y=1), Point(x=0, y=2)]
```

フィールドは変えられません。`p$x: 5` のような代入の書き方はありません。

## 一部を変えたコピー

`[名前: 値]` は、一部のフィールドだけを変えた新しい値を作る関数です。Java の `record` では、自分で `withX` を書くところです。

```java
record Point(int x, int y) {
    Point withX(int x) { return new Point(x, y); }
}

void main() {
    System.out.println(new Point(1, 2).withX(9));   // => Point[x=9, y=2]
}
```

```cake
let Point: [x@Int, y@Int]
let p: (1, 2) ~ Point

p ~ [x: 9] ~ outln
// => Point(x=9, y=2)
p ~ [x: 9, y: p$y + 1] ~ outln
// => Point(x=9, y=3)

let toOrigin: Point[x: 0, y: 0]        // 型を付けると、関数として取っておける
p ~ toOrigin ~ outln
// => Point(x=0, y=0)
```

入れ子のフィールドは、`$` でつないで書けます。

```cake
let Look: [color@String, bold@Bool]
let Label: [text@String, look@Look]
let a: ("hi", ("red", false) ~ Look) ~ Label

a ~ [look$color: "blue"] ~ outln
// => Label(text=hi, look=Look(color=blue, bold=false))
```

## メソッド

型の後の `{ }` に書きます。`self` は、Java の `this` にあたる**普通の引数**で、必ず最後に置きます。

```java
record Rect(double w, double h) {
    double area() { return w * h; }
    Rect scaled(double k) { return new Rect(w * k, h * k); }
}

void main() {
    var r = new Rect(2, 3);
    System.out.println(r.area());        // => 6.0
    System.out.println(r.scaled(2));     // => Rect[w=4.0, h=6.0]
}
```

```cake
let Rect: [w@Double, h@Double] {
    let area: { self | $w * $h }
    let scaled: { k, self | ($w * k, $h * k) ~ Self }
}

let r: (2.0, 3.0) ~ Rect
r$area ~ outln                 // 引数が self だけなら、( ) は付けない
// => 6.0
2.0 ~ r$scaled ~ outln         // ほかの引数は ~ で渡す
// => Rect(w=4.0, h=6.0)
```

- `$w` は `self$w` の省略です。本体の中では、ただ `w` と書いてもフィールドを指します（同じ名前の引数や変数があれば、そちらが優先）。
- `Self` は、その型自身です。`~ Self` で値を作り、型としても使えます。
- フィールドもメソッドも、同じ `$` で呼びます。使う側を変えずに、フィールドを計算に置き換えられます。

`$x` の左を省いたときは、まず `self`、`self` に `x` がなければ `it` を指します。

```cake
let Team: [name@String, members@Seq<String>] {
    // $length は、self にないので it$length になる
    let lengths: { self | $members$map { $length } }
}
("A", #("ann", "bob", "carol")) ~ Team ~ { t | t$lengths ~ outln }
// => [3, 3, 5]
```

## 静的なメンバー

`self` を受け取らないメンバーは、Java の `static` にあたり、`型.名前` で使います。値を作る関数（ファクトリーメソッド）は、ここに書きます。

```java
record Point(int x, int y) {
    static final Point ORIGIN = new Point(0, 0);
    static Point diagonal(int n) { return new Point(n, n); }
}

void main() {
    System.out.println(Point.ORIGIN);        // => Point[x=0, y=0]
    System.out.println(Point.diagonal(3));   // => Point[x=3, y=3]
}
```

```cake
let Point: [x@Int, y@Int] {
    let origin: (0, 0) ~ Self
    let diagonal@Int -> Self: { n | (n, n) ~ Self }
    let sum: { self | $x + $y }
}
Point.origin ~ outln
// => Point(x=0, y=0)
3 ~ Point.diagonal ~ outln
// => Point(x=3, y=3)

// self を受け取るものも、型.名前 なら普通の関数（Java の Point::sum）
Point.sum ~ #((1, 2) ~ Point, (3, 4) ~ Point)$map ~ outln
// => [3, 7]
```

## 後からメンバーを足す

型と同じ名前の [`namespace`](10-modules-and-java.md#namespace) を書くと、宣言した後でもメンバーを足せます。`Int`、`String`、`Seq` のような組み込みの型にも足せます。Java では、`Utils.shout(s)` のような static メソッドを作るところです。

```cake
namespace String { let shout: { self | self + "!" } }
namespace Int { let double: { self | self * 2 } }

"hey"$shout ~ outln
// => hey!
5$double ~ outln
// => 10
```

## 比較、表示、分解

- `=` は、すべてのフィールドを比べます。比べ方は [`@Eq`](07-traits.md#eqhashautohash) で、表示は [`@Show`](07-traits.md#演算子) で変えられます。
- `let (x, y): p` で、フィールドを取り出せます（[分解](01-basics.md#分解)）。

## 型引数

フィールドの型に `名前!` と書くと、型引数になります。宣言はいりません。

```java
record Box<T>(T value) {}

void main() {
    Box<Integer> b = new Box<>(1);
    System.out.println(b.value() + 1);   // => 2
}
```

```cake
let Box: [value@T!]
let b@Box<Int>: 1 ~ Box
b$value + 1 ~ outln
// => 2
```

くわしくは[型](09-types.md#型引数)にあります。

## Java のクラスにあって、レコードにないもの

| Java | Cake では |
|---|---|
| 変えられるフィールド | 変えたコピーを作る。状態が要るときは `var` を閉じ込めた[クロージャ](02-functions.md#クロージャ) |
| `private` などのアクセス修飾子 | なし。すべて公開 |
| 複数のコンストラクタ | `self` を受け取らないメンバーを使う |
| フィールドのないクラス | [`namespace`](10-modules-and-java.md#namespace)、または[フィールドのない enum のバリアント](06-enum-and-match.md) |
