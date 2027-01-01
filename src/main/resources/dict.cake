// キーと値の表 Dict と、重なりのない集まり Set。どちらも変更できない値で、足したり消したりすると新しい値になる。
//
//   let ages: #("Ann": 30, "Bob": 25)
//   ages#"Ann"                     30（なければエラー）
//   ("Eve" ~ ages$get) ? 0         0（$get は T?）
//   ("Eve", 41) ~ ages$put         足した Dict
//   { k, v | k + v } ~ ages$map    Seq
//
//   let s: #(3, 1, 3) ~ Set.of
//   3 ~ s$has                      true
//
// 並びは入れた順。キーが同じかどうかは = と同じ決まりなので、Seq やレコードもキーにできる
// （@Eq を実装した型は、@Hash か @AutoHash も実装すること）。

namespace Dicts {
    // order は入れた順
    let Entry: [key@K!, value@V!, order@Int]

    // ハッシュ値を 2 で割った余りで左右に分かれる木。hash は、そこまでに使っていない残り。
    // 足すときは、通った枝だけを作り直す
    let Node<K!, V!>: enum {
        Empty
        Leaf[hash@Int, entries@Seq<Entry<K!, V!>>]      // ハッシュ値の同じものが並ぶ（ふつうは 1 つ）
        Branch[left@Node<K!, V!>, right@Node<K!, V!>]
    }

    let hash: { k@_ | k ~ org.crpth.cake.node.Operators.keyHash }

    let find@Int -> K! -> Node<K!, V!> -> Entry<K!, V!>?: { h, k, node | node ~ match {
        Empty => Maybe.Null
        Leaf[g, es] => h = g ~ if { es$find { e | e$key = k } } { Maybe.Null }
        Branch[l, r] => (h / 2, k, h % 2 = 0 ~ if { l } { r }) ~ find
    } }

    let put@Int -> Entry<K!, V!> -> Node<K!, V!> -> Node<K!, V!>: { h, x, node | node ~ match {
        Empty => (h, #(x) ~ collect) ~ Node.Leaf
        Leaf[g, es] => h = g ~ if {
            let i: x$key ~ (es$map { e | e$key })$indexOf
            // すでにあるキーは、元の順番のまま値だけ替える
            i < 0 ~ if { (h, x ~ es$append ~ collect) ~ Node.Leaf } {
                (h, (i, (x$key, x$value, (es#i)$order) ~ Entry) ~ es$set ~ collect) ~ Node.Leaf
            }
        } { (h, x, (g, es) ~ split) ~ put }
        Branch[l, r] => h % 2 = 0 ~ if { ((h / 2, x, l) ~ put, r) ~ Node.Branch } { (l, (h / 2, x, r) ~ put) ~ Node.Branch }
    } }
    // 葉を 1 段下げる
    let split@Int -> Seq<Entry<K!, V!>> -> Node<K!, V!>: { g, es |
        let leaf: (g / 2, es) ~ Node.Leaf
        g % 2 = 0 ~ if { (leaf, Node.Empty) ~ Node.Branch } { (Node.Empty, leaf) ~ Node.Branch }
    }

    let remove@Int -> K! -> Node<K!, V!> -> Node<K!, V!>: { h, k, node | node ~ match {
        Empty => node
        Leaf[g, es] => {
            let rest: es$filter { e | (e$key = k) ~ not } ~ collect
            rest$isEmpty ~ if { Node.Empty } { (g, rest) ~ Node.Leaf }
        }
        Branch[l, r] => {
            let a: h % 2 = 0 ~ if { (h / 2, k, l) ~ remove } { l }
            let b: h % 2 = 0 ~ if { r } { (h / 2, k, r) ~ remove }
            a = Node.Empty && b = Node.Empty ~ if { Node.Empty } { (a, b) ~ Node.Branch }
        }
    } }

    let each@inline (Entry<K!, V!> -> _) -> Node<K!, V!> -> Unit: { f, node | node ~ match {
        Empty => unit
        Leaf[_, es] => { es ~ for { e | e ~ f }; unit }
        Branch[l, r] => { (f, l) ~ each; (f, r) ~ each }
    } }

    // 木の形はそのままで、値だけ替える
    let mapValues@(V! -> R!) -> Node<K!, V!> -> Node<K!, R!>: { f, node | node ~ match {
        Empty => Node.Empty
        Leaf[h, es] => (h, es$map { e | (e$key, e$value ~ f, e$order) ~ Entry } ~ collect) ~ Node.Leaf
        Branch[l, r] => ((f, l) ~ mapValues, (f, r) ~ mapValues) ~ Node.Branch
    } }
}

let Dict: [root@Dicts.Node<K!, V!>, size@Int, next@Int] {

    // ---------- 作る ----------

    let empty@Unit -> Dict<A!, B!>: { u | (Dicts.Node.Empty, 0, 0) ~ Dict }

    // #(k: v, …) の中身。同じキーがあれば、後のほうの値になる
    let zip@Seq<A!> -> Seq<B!> -> Dict<A!, B!>: { keys, values |
        var d@Dict<A!, B!>: unit ~ empty
        let vs: values ~ collect
        keys ~ mapIndexed { i, k | d: (k, vs#i) ~ d$put } ~ collect
        d
    }

    // 値の Seq から: f でキーを決める
    let by@(B! -> A!) -> Seq<B!> -> Dict<A!, B!>: { f, xs |
        var d@Dict<A!, B!>: unit ~ empty
        xs ~ for { x | d: (x ~ f, x) ~ d$put }
        d
    }
    // キーの Seq から: f で値を決める
    let with@(A! -> B!) -> Seq<A!> -> Dict<A!, B!>: { f, xs |
        var d@Dict<A!, B!>: unit ~ empty
        xs ~ for { x | d: (x, x ~ f) ~ d$put }
        d
    }

    // Java の Map から
    let of@java.util.Map -> Dict: { m |
        var d@Dict: unit ~ empty
        m$entrySet ~ seq ~ for { e@java.util.Map.Entry | d: (e$getKey, e$getValue) ~ d$put }
        d
    }

    // ---------- 引く ----------

    let get@K! -> Self -> V!?: { k, self |
        (k ~ Dicts.hash, k, $root) ~ Dicts.find ~ match { Value[e] => e$value ~ Maybe.Value; Null => Maybe.Null }
    }
    let has@K! -> Self -> Bool: { k, self |
        (k ~ Dicts.hash, k, $root) ~ Dicts.find ~ match { Value[_] => true; Null => false }
    }
    @At<K!, V!> {
        impl let at: { k, self |
            (k ~ Dicts.hash, k, $root) ~ Dicts.find ~ match { Value[e] => e$value; Null => panic { "キーがありません: " + k } }
        }
    }
    let isEmpty@Self -> Bool: { self | $size = 0 }

    // ---------- 変えた Dict ----------

    let put@K! -> V! -> Self -> Self: { k, v, self |
        let more: k ~ self$has ~ if { 0 } { 1 }
        ((k ~ Dicts.hash, (k, v, $next) ~ Dicts.Entry, $root) ~ Dicts.put, $size + more, $next + 1) ~ Self
    }
    let remove@K! -> Self -> Self: { k, self |
        k ~ self$has ~ if { ((k ~ Dicts.hash, k, $root) ~ Dicts.remove, $size - 1, $next) ~ Self } { self }
    }
    // 今の値（なければ start）を f で変えて入れる: ("a", 0, { n | n + 1 }) ~ d$update
    let update@K! -> V! -> inline (V! -> V!) -> Self -> Self: { k, start, f, self | (k, (k ~ self$get ? start) ~ f) ~ self$put }
    // other を上に重ねる（同じキーは other の値）
    let merge@Self -> Self -> Self: { other, self |
        var d: self
        other$entries ~ for { e | d: (e$key, e$value) ~ d$put }
        d
    }

    // ---------- 並べる（入れた順）----------

    let entries@Self -> Seq<Dicts.Entry<K!, V!>>: { self |
        let b: unit ~ Builder
        ({ e | e ~ b$add }, $root) ~ Dicts.each
        let all@Seq<Dicts.Entry<K!, V!>>: b$build
        all$sortBy { e | e$order } ~ collect
    }
    let keys@Self -> Seq<K!>: { self | self$entries$map { e | e$key } ~ collect }
    let values@Self -> Seq<V!>: { self | self$entries$map { e | e$value } ~ collect }

    // ---------- まとめて ----------

    let each@inline (K! -> V! -> _) -> Self -> Self: { f, self | self$entries ~ for { e | (e$key, e$value) ~ f }; self }
    let map@(K! -> V! -> R!) -> Self -> Seq<R!>: { f, self | self$entries$map { e | (e$key, e$value) ~ f } ~ collect }
    let filter@inline (K! -> V! -> Bool) -> Self -> Self: { f, self |
        var d@Self: self
        self$entries ~ for { e | (e$key, e$value) ~ f ~ if { unit } { d: e$key ~ d$remove; unit } }
        d
    }
    let mapValues@(V! -> R!) -> Self -> Dict<K!, R!>: { f, self |
        ((f, $root) ~ Dicts.mapValues, $size, $next) ~ Dict
    }
    // 条件に合うものが 1 つでもあるか、すべて合うか
    let any@inline (K! -> V! -> Bool) -> Self -> Bool: { f, self | self$entries$any { e | (e$key, e$value) ~ f } }
    let all@inline (K! -> V! -> Bool) -> Self -> Bool: { f, self | self$entries$all { e | (e$key, e$value) ~ f } }

    let toJava@Self -> java.util.Map: { self |
        let m: unit ~ java.util.LinkedHashMap<>
        self$entries ~ for { e | (e$key, e$value) ~ m$put }
        m
    }

    // a + b は a の上に b を重ねたもの
    @Add { impl let add: { o, self | o ~ self$merge } }
    // 並びは比べない
    @Eq { impl let eq: { o, self | $size = o$size && (self$entries$all { e | (e$key ~ o$get) = (e$value ~ Maybe.Value) }) } }
    @Hash { impl let hash: { self | (self$entries$map { e | (e$key ~ Dicts.hash) % 65536 * 31 + (e$value ~ Dicts.hash) % 65536 })$sum } }
    @Show { impl let show: { self |
        $size = 0 ~ if { "[:]" } { "[" + (", " ~ (self$entries$map { e | (e$key ~ str) + ": " + (e$value ~ str) })$join) + "]" }
    } }
}

// 重なりのない集まり。並びは入れた順。Seq の関数（$map、$filter など）も使える
let Set: [dict@Dict<T!, Bool>] {
    let empty@Unit -> Set<A!>: { u | (unit ~ Dict.empty) ~ Set }
    let toJava@Self -> java.util.Set: { self |
        let m: unit ~ java.util.LinkedHashSet<>
        self$items ~ for { x | x ~ m$add }
        m
    }
    let of@Seq<A!> -> Set<A!>: { xs | (({ x | true }, xs) ~ Dict.with) ~ Set }

    let size@Self -> Int: { self | $dict$size }
    let isEmpty@Self -> Bool: { self | $dict$isEmpty }
    let has@T! -> Self -> Bool: { x, self | x ~ $dict$has }
    let contains@T! -> Self -> Bool: { x, self | x ~ $dict$has }
    let put@T! -> Self -> Self: { x, self | (x, true) ~ $dict$put ~ Self }
    let remove@T! -> Self -> Self: { x, self | x ~ $dict$remove ~ Self }
    let items@Self -> Seq<T!>: { self | $dict$keys }

    let union@Self -> Self -> Self: { o, self | o$dict ~ $dict$merge ~ Self }                      // どちらかにある
    let intersect@Self -> Self -> Self: { o, self | $dict$filter { k, _v | k ~ o$has } ~ Self }    // どちらにもある
    let minus@Self -> Self -> Self: { o, self | $dict$filter { k, _v | k ~ o$has ~ not } ~ Self }  // o にない
    let isIn@Self -> Self -> Bool: { o, self | self$items$all { x | x ~ o$has } }                  // すべて o にある

    @Seq<T!> { impl let iterator: { self | self$items$iterator } }
    @Add { impl let add: { o, self | o ~ self$union } }
    @Sub { impl let sub: { o, self | o ~ self$minus } }
    @Eq { impl let eq: { o, self | $dict = o$dict } }
    @Hash { impl let hash: { self | $dict$hash } }
    @Show { impl let show: { self | "{" + (", " ~ (self$items$map { x | x ~ str })$join) + "}" } }
}

namespace Seq {
    // f の値ごとにまとめた Dict。キーは最初に出てきた順
    let groupBy@(T! -> K!) -> Seq<T!> -> Dict<K!, Seq<T!>>: { f, self |
        let groups: unit ~ java.util.LinkedHashMap<>          // まとめる間だけ使う
        self ~ for { x |
            let k: x ~ f
            k ~ groups$containsKey ~ if { unit } { (k, unit ~ Builder) ~ groups$put; unit }
            let b@Builder: k ~ groups$get
            x ~ b$add
        }
        var d@Dict<K!, Seq<T!>>: unit ~ Dict.empty
        groups$entrySet ~ seq ~ for { e@java.util.Map.Entry |
            let b@Builder: e$getValue
            let k@Dyn: e$getKey
            d: (k, b$build) ~ d$put
        }
        d
    }
    // f の値ごとの個数
    let countBy@(T! -> K!) -> Seq<T!> -> Dict<K!, Int>: { f, self |
        var d@Dict<K!, Int>: unit ~ Dict.empty
        self ~ for { x | d: (x ~ f, 0, { n | n + 1 }) ~ d$update }
        d
    }
}
