# 8. 継承

前: [trait と演算子](07-traits.md) ・ [目次](../../README.md#文法ガイド) ・ 次: [型](09-types.md)

## 書き方

`let 型: [フィールド] <- 親[引数]` と書きます。`[ ]` の中は親に渡す値で、自分のフィールドを使った式を書けます。Java の `extends` と `super(…)` を、1 か所にまとめた形です。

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

static void greet(Animal a) { System.out.println(a.hello()); }

void main() {
    greet(new Dog("ポチ", 3));   // => 私はポチ、3歳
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

- 親は 1 つだけです。trait と interface は、いくつでも実装できます。
- どのレコードも継承できます。`final` や `sealed` はありません。enum のバリアントは継承できません。

## フィールド

親のフィールドは、子でもそのまま使えます。子に同じ名前のフィールドを書くと、親と**同じ 1 つの**フィールドになるので、親にはそのまま渡します。Java では、同じ名前なら別のフィールドが 2 つできます。

```cake
let Rect: [w@Int, h@Int] {
    let area: { self | $w * $h }
}
let Wide: [w@Int] <- Rect[w, 2] {
    let half: { self | $h / 2 }        // 親のフィールドも使える
}

let r: 5 ~ Wide
r$h ~ outln
// => 2
r$area ~ outln
// => 10
r ~ [h: 10] ~ outln                    // コピーは、親のフィールドも対象
// => Wide(w=5, h=10)
```

自分のフィールドを足さないときは `[]` と書き、`unit` を渡して作ります。

```cake
let Rect: [w@Int, h@Int]
let UnitRect: [] <- Rect[1, 1]
(unit ~ UnitRect)$w ~ outln
// => 1
```

## 上書き

親のメンバーを上書きするときは、`impl let` と書きます。Java の `@Override` は省略できますが、Cake の `impl` は必須です。うっかり同じ名前を使うと、エラーになります。

```cake-error
let A: [n@Int] { let hi: { self | "A" } }
let B: [n@Int] <- A[n] {
    let hi: { self | "B" }
}
// 型エラー: hi は A のメンバーなので impl を付けてください
```

親が実装した trait のメンバーも、`@Trait` を付けずに、本体に `impl let` と書いて上書きします。

## super

| 書き方 | 呼ばれるもの | Java |
|---|---|---|
| `super$hello` | 親の実装 | `super.hello()` |
| `(x, super) ~ Super.add` | 親の実装（関数の形） | `super.add(x)` |
| `self$hello` | 値の型の実装 | `this.hello()` |
| `self ~ Super.hello` | 値の型の実装（`self$hello` と同じ） | `this.hello()` |

`super` は、`self` を受け取る関数の中で、上の形でだけ使えます。`super` だけを変数に入れたり、ほかの関数に渡したりはできません。

## Java のクラスの継承

Java のクラスも、同じ書き方で継承できます。`[ ]` の中が、Java のコンストラクタに渡ります。

```java
import java.util.*;

class Counted extends ArrayList<String> {
    final String label;
    Counted(String label) { this.label = label; }
    @Override public boolean add(String x) { return super.add(label + x); }
}

void main() {
    var c = new Counted("#");
    c.add("a");
    System.out.println(c);   // => [#a]
}
```

```cake
use java.util.ArrayList

let Counted: [label@String] <- ArrayList[] {
    impl let add: { x@_, self | $label + x ~ super$add }
}
let c: "#" ~ Counted
"a" ~ c$add
c ~ outln
// => [#a]
```

- `protected` のメソッドも上書きできます。抽象クラスの抽象メソッドは、すべて `impl let` で実装します。
- 同じ名前のメソッドがいくつもあるときは、引数の数、引数に書いた型の順で選びます。
- Java のクラスを継承した値を `[x: …]` でコピーすると、親のコンストラクタを呼び直します。リストの中身のような、Java 側の状態は写りません。
