# 7. trait と演算子

前: [enum と match](06-enum-and-match.md) ・ [目次](../../README.md#文法ガイド) ・ 次: [継承](08-inheritance.md)

## trait

Java の `interface` にあたります。値のない `let` が抽象メソッド、値のある `let` が `default` メソッドです。

```java
interface Named {
    String name();
    default String hello() { return "こんにちは、" + name(); }
}

record Dog(int id) implements Named {
    public String name() { return "犬" + id; }
}

static String greet(Named n) { return n.hello() + "!"; }

void main() {
    System.out.println(greet(new Dog(7)));   // => こんにちは、犬7!
}
```

```cake
let Named: trait {
    let name@Self -> String                          // 実装が必要。型は必ず書く
    let hello: { self | "こんにちは、" + self$name }   // 既定の実装
}

let Dog: [id@Int] {
    @Named { impl let name: { self | "犬" + $id } }
}

let greet@Named -> String: { n | n$hello + "!" }     // trait は型として使える
7 ~ Dog ~ greet ~ outln
// => こんにちは、犬7!
```

- 実装は、型の本体の `@Trait { }` の中に `impl let` で書きます。実装する trait がいくつもあれば、その数だけ並べます。
- 型を宣言した後で実装することもできます（[下の節](#後から実装する)）。Java では、クラスの宣言を書き換えないとできません。
- 足りないメンバーや、trait にない名前は型エラーになります。

```cake-error
let Named: trait { let name@Self -> String }
let Dog: [id@Int] {
    @Named { impl let nama: { self | "犬" } }
}
// 型エラー: Named に nama はありません
```

### 後から実装する

型と同じ名前の [`namespace`](10-modules-and-java.md#namespace) の中に `@Trait { }` を書くと、宣言を変えずに実装を足せます。

```cake
let Dog: [id@Int]

let Named: trait { let name@Self -> String }
namespace Dog {
    @Named { impl let name: { self | "犬" + $id } }
}

let greet@Named -> String: { n | "こんにちは、" + n$name }
7 ~ Dog ~ greet ~ outln
// => こんにちは、犬7
```

### 値のメンバーと、フィールドでの実装

メンバーは関数でなくてもかまいません。`impl<Trait>` をフィールドに付けると、そのフィールドで trait のメンバーを実装できます。

```java
interface Sized { int size(); }
record Box(int size) implements Sized {}   // 同じ名前のアクセサーが実装になる

void main() {
    System.out.println(new Box(3).size());   // => 3
}
```

```cake
let Sized: trait {
    let size@Int
    let isBig: { self | self$size > 10 }
}
let Box: [impl<Sized> size@Int, label@String]
let Unit1: [name@String] { @Sized { impl let size: 1 } }

let show@Sized -> String: { s | s$size + " " + s$isBig }
(30, "箱") ~ Box ~ show ~ outln
// => 30 true
"単位" ~ Unit1 ~ show ~ outln
// => 1 false
```

### 型引数

trait の型引数は、名前の後に `<T!>` と書きます。実装するときは `@Box<Int>` のように決めます。

```java
interface Box<T> { T get(); }
record IntBox(int n) implements Box<Integer> {
    public Integer get() { return n; }
}

static int plusOne(Box<Integer> b) { return b.get() + 1; }

void main() {
    System.out.println(plusOne(new IntBox(3)));   // => 4
}
```

```cake
let Box<T!>: trait { let get@Self -> T! }
let IntBox: [n@Int] {
    @Box<Int> { impl let get: { self | $n } }
}

let plusOne@Box<Int> -> Int: { b | b$get + 1 }
3 ~ IntBox ~ plusOne ~ outln
// => 4
```

### 実装しているかを調べる

Java の `instanceof` には、`is` を使います。`if` の中では、その型として使えます（[型の絞り込み](09-types.md#is-と型の絞り込み)）。

## Java の interface

Java の interface も、trait と同じ書き方で実装できます。`use` で取り込むか、パッケージから書きます。

```java
import java.util.*;

record ByLength() implements Comparator<String> {
    public int compare(String a, String b) { return a.length() - b.length(); }
}

void main() {
    var words = new ArrayList<>(List.of("ccc", "a", "bb"));
    words.sort(new ByLength());
    System.out.println(words);   // => [a, bb, ccc]
}
```

```cake
use java.util.Comparator
use java.util.ArrayList

let ByLength: [sign@Int] {
    @Comparator<String> {
        impl let compare: { a, b, self | $sign * (a$length - b$length) }
    }
}

let words: unit ~ ArrayList<>
#("ccc", "a", "bb") ~ for { w | w ~ words$add }
1 ~ ByLength ~ words$sort
words ~ outln
// => [a, bb, ccc]
```

### 関数を渡す

`Runnable` や `Comparator` のように、実装するメソッドが 1 つだけの interface（関数型 interface）を受け取る引数には、Java のラムダと同じように、関数をそのまま渡せます。

```java
import java.util.*;

void main() throws Exception {
    var words = new ArrayList<>(List.of("ccc", "a", "bb"));
    words.sort((a, b) -> a.length() - b.length());
    System.out.println(words);   // => [a, bb, ccc]

    var t = new Thread(() -> System.out.println("別のスレッド"));   // => 別のスレッド
    t.start();
    t.join();
}
```

```cake
use java.util.ArrayList

let words: unit ~ ArrayList<>
#("ccc", "a", "bb") ~ for { w | w ~ words$add }
{ a@String, b@String | a$length - b$length } ~ words$sort
words ~ outln
// => [a, bb, ccc]

let t: { "別のスレッド" ~ outln } ~ java.lang.Thread
t$start
t$join
// => 別のスレッド
```

引数でないところでは、`~ 型` でその interface の値にします。

```cake
use java.util.Comparator

let byLength: { a@String, b@String | a$length - b$length } ~ Comparator
("aaa", "b") ~ byLength$compare ~ outln
// => 2
("aaa", "b") ~ byLength$reversed$compare ~ outln
// => -2
```

- Java が渡す値の型は分からないことが多いので、`a@String` のように書くと、中身も型検査されます。
- 引数の数と戻り値の型が合わなければ、型エラーになります。
- `submit` のように `Runnable` と `Callable` のどちらも受け取れるときは、値を返すほう（`Callable`）になります。それでも決まらなければエラーになるので、`{ … } ~ 型` の形で渡してください。
- `null` は `unit` として渡され、関数が返した `unit` は `null` になります。

## 演算子

Java では、自分の型に `+` を使えません。Cake では、決まった trait を実装すると使えるようになります。

```java
record Vec(double x, double y) {
    Vec add(Vec o) { return new Vec(x + o.x, y + o.y); }
    Vec scale(double k) { return new Vec(x * k, y * k); }
}

void main() {
    var v = new Vec(1, 2);
    System.out.println(v.add(v.scale(2)));   // => Vec[x=3.0, y=6.0]
}
```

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
v / 2 ~ outln
// => (0.5, 1.0)
```

| trait | 書くメンバー | 使えるようになるもの |
|---|---|---|
| `@Add` | `add@Self -> Self -> Self` | `a + b` |
| `@Sub` | `sub@Self -> Self -> Self` | `a - b` |
| `@Mul` | `mul@Self -> Self -> Self` | `a * b` |
| `@Div` | `div@Self -> Self -> Self` | `a / b` |
| `@Neg` | `neg@Self -> Self` | `-a` |
| `@Scale` | `scale@Double -> Self -> Self` | 数との `a * 2`、`2 * a`、`a / 2` |
| `@Eq` | `eq@Self -> Self -> Bool` | `a = b`、`a != b` |
| `@Hash` | `hash@Self -> Int` | `HashMap` のキー、`$distinct` など |
| `@Ord` | `compare@Self -> Self -> Int` | `a < b`、`a >= b` など、`$sort`、`$min`、`$max` |
| `@At<K, V>` | `at@K -> Self -> V` | `a#key` |
| `@Show` | `show@Self -> String` | `~ outln` や、文字列との `+` での表示 |

- `a - b` は `b ~ a$sub` として呼ばれます。引数の並びは、右側（`o`）が先、`self` が後です。
- これらの trait は、`@Add` などと書くだけで自動で読み込まれます。
- 新しい記号の演算子は作れません。

### 違う型どうしの計算

右辺や結果が自分と違う型のときは、`@Add<右辺の型, 結果の型>` と書きます。`Add`、`Sub`、`Mul`、`Div` で使え、右辺の型を変えていくつでも書けます。

```cake
let Days: [n@Int]
let Day: [number@Int] {
    @Add<Days, Self> { impl let add: { d, self | ($number + d$n) ~ Self } }
    @Sub<Days, Self> { impl let sub: { d, self | ($number - d$n) ~ Self } }
    @Sub<Self, Days> { impl let sub: { o, self | ($number - o$number) ~ Days } }
}

let a: 10 ~ Day
let b: a + (3 ~ Days)
b ~ outln
// => Day(number=13)
b - a ~ outln
// => Days(n=3)
```

- 使うものは、右辺の型で選びます。書いていない型なら型エラーです。`Double` と書いた所に `Int` の値は渡せません。
- 左辺が自分の型のときだけ使えます（`a + 3` を決めても、`3 + a` は使えません）。
- 普通の `@Sub` と `@Sub<…>` は、同じ型に一緒には書けません。自分どうしの引き算も `@Sub<Self, Self>` と書きます。
- `@Add<String, …>` は書けません。文字列との `+` は、いつも連結です。
- 型としては使えません。`{ x@Sub<Days, Day> | … }` のような引数は書けません。

### 大小の比較

`@Ord` の `compare` は、Java の `compareTo` と同じ決まりです。`self` のほうが小さければ負の数、同じなら 0、大きければ正の数を返します。

```java
import java.util.*;

record Version(int major, int minor) implements Comparable<Version> {
    public int compareTo(Version o) {
        return major == o.major ? minor - o.minor : major - o.major;
    }
}

void main() {
    var a = new Version(1, 2);
    var b = new Version(1, 10);
    System.out.println(a.compareTo(b) < 0);            // => true
    System.out.println(Collections.max(List.of(a, b))); // => Version[major=1, minor=10]
}
```

```cake
let Version: [major@Int, minor@Int] {
    @Ord { impl let compare: { o, self |
        $major = o$major ~ if { $minor - o$minor } { $major - o$major }
    } }
}

let a: (1, 2) ~ Version
let b: (1, 10) ~ Version
a < b ~ outln
// => true
#(b, a)$sort$map { v | v$minor } ~ outln
// => [2, 10]
#(a, b)$max$get$minor ~ outln
// => 10
```

- `@Ord` を付けた型は Java の `Comparable` にもなるので、`TreeMap` のキーなどに使えます。
- `=` は変わりません。`compare` が 0 になる値を等しいことにするなら、`@Eq` も書きます。

### Eq、Hash、AutoHash

レコードの `=` は、すべてのフィールドを比べます。違う比べ方をしたいときに `@Eq` を書きます。`@Eq` は Java の `equals`、`@Hash` は `hashCode` にもなります。

```java
record Ratio(int n, int d) {
    @Override public boolean equals(Object o) {
        return o instanceof Ratio r && n * r.d == r.n * d;
    }
    @Override public int hashCode() { return Double.hashCode(n * 1.0 / d); }
}

void main() {
    System.out.println(new Ratio(1, 2).equals(new Ratio(2, 4)));   // => true
}
```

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

- `@AutoHash` と書くと、すべてのフィールドから計算するハッシュをコンパイラが作ります。`{ }` はいりません。すべてのフィールドが等しくないと等しくならない `eq` に使います。
- `@Eq` だけで、`@Hash` も `@AutoHash` もないと、警告が出ます。Java では `hashCode` の書き忘れに気づけないところです。

enum では、バリアントではなく enum の本体に書きます。
