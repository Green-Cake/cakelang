// JSON の読み書き
//
//   use `json`
//   let j: "{\"name\": \"Ann\", \"tags\": [1, 2]}" ~ Json.parse       Result<Json>
//   ("name" ~ j$get$at) ~ match { Json.Str[s] => s; _ => "?" }     Ann
//
//   let Person: [name@String, age@Int, email@String?]
//   (text, Person) ~ Json.read       型に合わせて値を作る（Result<Person>）
//   p ~ Json.write                   {"name":"Ann","age":30,"email":null}
//
// 型と JSON の対応:
//   レコード … オブジェクト。T? のフィールドは、null でも、なくてもよい
//   Dict<String, T> … オブジェクト        Seq<T> と Set<T> … 配列
//   enum … フィールドのないバリアントは名前の文字列、あるものは {"type": "名前", フィールド…}

namespace Jsons {
    let failure@String -> Dyn: { msg |
        let r@Result<Dyn>: msg ~ java.lang.IllegalArgumentException<String> ~ Result.Error
        r$get
    }

    let numberText@java.lang.Number -> String: { n |
        let d: n$doubleValue
        (d ~ java.lang.Double.isFinite) ~ if { n ~ str } { ("JSON にできない数です: " + n) ~ failure }
    }
    let quote@String -> String: { s |
        let out: "\"" ~ java.lang.StringBuilder<String>
        0..<s$length ~ for { i |
            let c: i ~ s$codePointAt
            c ~ match {
                34 => "\\\""
                92 => "\\\\"
                10 => "\\n"
                13 => "\\r"
                9  => "\\t"
                _  => c < 32 ~ if { "\\u00" + (c < 16 ~ if { "0" } { "" }) + (c ~ java.lang.Integer.toHexString) } { (i, i + 1) ~ s$substring }
            } ~ out$append<String>
        }
        "\"" ~ out$append<String>
        out$toString
    }
}

let Json: enum {
    Null
    Bool[value@java.lang.Boolean]
    Num[value@java.lang.Number]
    Str[value@String]
    Arr[values@Seq<Json>]
    Obj[entries@Dict<String, Json>]

    // ---------- 中を見る ----------

    // key の値。なければ（オブジェクトでなくても）Json.Null
    let at@String -> Self -> Self: { key, self | self ~ match { Obj[fs] => (key ~ fs$get) ? Json.Null; _ => Json.Null } }
    // i 番目（0 から）。なければ Json.Null
    let index@Int -> Self -> Self: { i, self | self ~ match { Arr[xs] => i >= 0 && i < xs$size ~ if { xs#i } { Json.Null }; _ => Json.Null } }
    // "a.b.0" のような道をたどる
    let path@String -> Self -> Self: { p, self |
        var now@Json: self
        "." ~ p$splitBy ~ for { key |
            now: now ~ match {
                Arr[_] => ("[0-9]{1,9}" ~ key$matches) ~ if { (key ~ java.lang.Integer.parseInt<String>)$get ~ now$index } { Json.Null }
                _ => key ~ now$at
            }
        }
        now
    }
    // 種類が違えば null
    let str@Self -> String?: { self | self ~ match { Str[s] => s; _ => Maybe.Null } }
    let int@Self -> Int?: { self | self ~ match { Num[n] => (n$doubleValue = n$intValue) ~ if { n$intValue }; _ => Maybe.Null } }
    let double@Self -> Double?: { self | self ~ match { Num[n] => n$doubleValue; _ => Maybe.Null } }
    let bool@Self -> java.lang.Boolean?: { self | self ~ match { Bool[b] => b; _ => Maybe.Null } }
    let items@Self -> Seq<Json>: { self | self ~ match { Arr[xs] => xs; _ => #() } }
    let fields@Self -> Dict<String, Json>: { self | self ~ match { Obj[fs] => fs; _ => unit ~ Dict.empty } }

    // ---------- 書く ----------

    // indent が負なら 1 行で、0 以上なら字下げして書く
    let writeTo@java.lang.StringBuilder -> Int -> Self -> Unit: { out, indent, self |
        let add@String -> Unit: { s | s ~ out$append<String>; unit }
        let inner: indent < 0 ~ if { indent } { indent + 1 }
        let line@Int -> Unit: { n | n >= 0 ~ if { "\n" + (n ~ "  "$repeat) ~ add } { unit } }
        self ~ match {
            Null    => "null" ~ add
            Bool[b] => "" + b ~ add
            Num[n]  => n ~ Jsons.numberText ~ add
            Str[s]  => s ~ Jsons.quote ~ add
            Arr[xs] => xs$isEmpty ~ if { "[]" ~ add } {
                "[" ~ add
                0..<xs$size ~ for { i |
                    i > 0 ~ if { "," ~ add }
                    inner ~ line
                    (out, inner) ~ (xs#i)$writeTo
                }
                indent ~ line
                "]" ~ add
            }
            Obj[fs] => fs$isEmpty ~ if { "{}" ~ add } {
                "{" ~ add
                let es: fs$entries
                0..<es$size ~ for { i |
                    let e: es#i
                    i > 0 ~ if { "," ~ add }
                    inner ~ line
                    (e$key ~ Jsons.quote) + (indent < 0 ~ if { ":" } { ": " }) ~ add
                    (out, inner) ~ e$value$writeTo
                }
                indent ~ line
                "}" ~ add
            }
        }
    }

    @Show { impl let show: { self |
        let out: unit ~ java.lang.StringBuilder<>
        (out, -1) ~ self$writeTo
        out$toString
    } }
}

namespace Jsons {
    // ---------- 文字列から Json へ ----------

    let Reader: [text@String, pos@java.util.concurrent.atomic.AtomicInteger] {
        // 空白を飛ばして、次の文字のコード。終わりなら -1
        let peek@Self -> Int: { self |
            var i@Int: $pos$get
            let n: $text$length
            loop { i < n && ((i ~ $text$codePointAt) ~ isSpace) ~ if { i: i + 1; true } { false } }
            i ~ $pos$set
            i < n ~ if { i ~ $text$codePointAt } { -1 }
        }
        let isSpace@Int -> Bool: { c | c = 32 || c = 10 || c = 13 || c = 9 }
        let skip@Int -> Self -> Unit: { n, self | n ~ $pos$addAndGet; unit }

        let fail@String -> Self -> Dyn: { msg, self |
            let before: (0, ($pos$get, $text$length) ~ java.lang.Math.min<Int, Int>) ~ $text$substring
            let line: "\n" ~ before$splitBy
            (line$size + "行" + ((line#(line$size - 1))$length + 1) + "列: " + msg) ~ failure
        }

        let value@Int -> Self -> Json: { depth, self |
            depth > 200 ~ if { "入れ子が深すぎます" ~ self$fail }
            self$peek ~ match {
                123 => depth ~ self$obj
                91  => depth ~ self$arr
                34  => self$string ~ Json.Str
                116 => ("true", true ~ Json.Bool) ~ self$word
                102 => ("false", false ~ Json.Bool) ~ self$word
                110 => ("null", Json.Null) ~ self$word
                -1  => "途中で終わっています" ~ self$fail
                c   => c = 45 || (c >= 48 && c <= 57) ~ if { self$number } { "ここには値が必要です" ~ self$fail }
            }
        }

        let word@String -> Json -> Self -> Json: { w, v, self |
            (w, $pos$get) ~ $text$startsWith ~ if { w$length ~ self$skip; v } { "ここには値が必要です" ~ self$fail }
        }

        let obj@Int -> Self -> Json: { depth, self |
            1 ~ self$skip
            let keys: unit ~ Builder
            let values: unit ~ Builder
            self$peek = 125 ~ if { 1 ~ self$skip } { loop {
                self$peek != 34 ~ if { "オブジェクトのキーは \" で始まります" ~ self$fail }
                self$string ~ keys$add
                self$peek != 58 ~ if { "キーの後には : が必要です" ~ self$fail }
                1 ~ self$skip
                (depth + 1) ~ self$value ~ values$add
                125 ~ self$more
            } }
            (keys$build, values$build) ~ Dict.zip ~ Json.Obj
        }

        let arr@Int -> Self -> Json: { depth, self |
            1 ~ self$skip
            let b: unit ~ Builder
            self$peek = 93 ~ if { 1 ~ self$skip } { loop {
                (depth + 1) ~ self$value ~ b$add
                93 ~ self$more
            } }
            b$build ~ Json.Arr
        }

        // , なら続き、close なら終わり
        let more@Int -> Self -> Bool: { close, self |
            let c: self$peek
            c != 44 && c != close ~ if { (", か " + (close = 93 ~ if { "]" } { "}" }) + " が必要です") ~ self$fail }
            1 ~ self$skip
            c = 44
        }

        let string@Self -> String: { self |
            1 ~ self$skip
            let out: unit ~ java.lang.StringBuilder<>
            loop {
                var i@Int: $pos$get
                let from: i
                let n: $text$length
                // 普通の文字が続くところは、まとめて写す
                loop { i < n && ((i ~ $text$codePointAt) ~ isPlain) ~ if { i: i + 1; true } { false } }
                (from, i) ~ $text$substring ~ out$append<String>
                i ~ $pos$set
                i >= n ~ if { "文字列が \" で閉じられていません" ~ self$fail }
                let c: i ~ $text$codePointAt
                c = 34 ~ if { 1 ~ self$skip; false } {
                    c != 92 ~ if { "文字列の中の改行などは \\n のように書きます" ~ self$fail }
                    self$escape ~ out$append<String>
                    true
                }
            }
            out$toString
        }
        let isPlain@Int -> Bool: { c | c != 34 && c != 92 && c >= 32 }

        let escape@Self -> String: { self |
            let i@Int: $pos$get + 1
            let c: i < $text$length ~ if { i ~ $text$codePointAt } { -1 }
            2 ~ self$skip
            c ~ match {
                34  => "\""
                92  => "\\"
                47  => "/"
                110 => "\n"
                116 => "\t"
                114 => "\r"
                98  => 8 ~ java.lang.Character.toString<Int>
                102 => 12 ~ java.lang.Character.toString<Int>
                117 => {
                    let end: i + 5
                    let hex: end <= $text$length ~ if { (i + 1, end) ~ $text$substring } { "" }
                    "[0-9a-fA-F]{4}" ~ hex$matches ~ if { 4 ~ self$skip; ((hex, 16) ~ java.lang.Integer.parseInt)$get ~ java.lang.Character.toString<Int> } { "\\u の後には 16 進の 4 桁が必要です" ~ self$fail }
                }
                _   => "\\ の後の文字が正しくありません" ~ self$fail
            }
        }

        let number@Self -> Json: { self |
            var i@Int: $pos$get
            let from: i
            let n: $text$length
            loop { i < n && ((i ~ $text$codePointAt) ~ isNumeric) ~ if { i: i + 1; true } { false } }
            let s: (from, i) ~ $text$substring
            "-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?" ~ s$matches ~ if { unit } { "数の書き方が正しくありません" ~ self$fail; unit }
            i ~ $pos$set
            s ~ Jsons.toNumber ~ Json.Num
        }
        let isNumeric@Int -> Bool: { c | (c >= 48 && c <= 57) || c = 45 || c = 43 || c = 46 || c = 101 || c = 69 }
    }

    // 整数は、入る大きさの Int、Long、BigInteger。小数と指数は Double
    let toNumber@String -> java.lang.Number: { s |
        "-?[0-9]+" ~ s$matches ~ if {
            let b: (s ~ java.math.BigInteger<String>)
            b$bitLength < 32 ~ if { b$intValue } { b$bitLength < 64 ~ if { b$longValue } { b } }
        } { (s ~ java.lang.Double.parseDouble<String>)$get }
    }

    // ---------- 値から Json へ ----------

    let encode<Json>: { v | v }
    let encode<String>: { v | v ~ Json.Str }
    let encode<Char>: { v | v ~ str ~ Json.Str }
    let encode<java.lang.Number>: { v | v ~ Json.Num }
    let encode<Bool>: { v | v ~ Json.Bool }
    let encode<Unit>: { _ | Json.Null }
    let encode<Maybe>: { v | v ~ match { Value[x] => x ~ toJson; Null => Json.Null } }
    let encode<Dict>: { v | v$mapValues { x | x ~ toJson } ~ Json.Obj }
    let encode<java.util.Map>: { v | v ~ Dict.of ~ toJson }
    let encode<Seq>: { v | v$map { x | x ~ toJson } ~ collect ~ Json.Arr }
    // レコードと enum のバリアント
    let encode<_>: { v |
        v ~ org.crpth.cake.TypeInfo.isRecord ~ if { unit } { ("JSON にできない値です: " + v) ~ failure; unit }
        let name: v ~ org.crpth.cake.TypeInfo.variantOf
        let es@Seq<Seq>: v ~ org.crpth.cake.TypeInfo.entries
        let fields@Dict<String, Json>: (es$map { e | (e#0) ~ str } ~ collect, es$map { e | (e#1) ~ toJson } ~ collect) ~ Dict.zip
        name = "" ~ if { fields ~ Json.Obj } { fields$isEmpty ~ if { name ~ Json.Str } { fields ~ #("type": name ~ Json.Str)$merge ~ Json.Obj } }
    }
    let toJson@Dyn -> Json: { v | v ~ encode }

    // ---------- Json から型の値へ ----------

    let kindOf@Json -> String: match {
        Null => "null"
        Bool[_] => "true か false"
        Num[n] => "数 " + n
        Str[_] => "文字列"
        Arr[_] => "配列"
        Obj[_] => "オブジェクト"
    }
    let mismatch@Json -> String -> String -> Dyn: { j, want, at | (at + ": " + want + "が必要ですが、" + (j ~ kindOf) + "です") ~ failure }

    // at は、エラーに書く場所
    let decode@Json -> org.crpth.cake.TypeInfo -> String -> Dyn: { j, t, at | t$getKind ~ match {
        "Dyn"    => j ~ plain
        "String" => j ~ match { Str[s] => s; _ => (j, "文字列", at) ~ mismatch }
        "Bool"   => j ~ match { Bool[b] => b; _ => (j, "true か false", at) ~ mismatch }
        "Char"   => j ~ match { Str[s] => s$length = 1 ~ if { 0 ~ s$charAt } { (j, "1 文字の文字列", at) ~ mismatch }; _ => (j, "1 文字の文字列", at) ~ mismatch }
        "Int"    => (j, at, 32, "Int に入る整数") ~ integer ~ { n | n$intValue }
        "Long"   => (j, at, 64, "Long に入る整数") ~ integer ~ { n | n$longValue }
        "Short"  => (j, at, 16, "Short に入る整数") ~ integer ~ { n | n$shortValue }
        "Byte"   => (j, at, 8, "Byte に入る整数") ~ integer ~ { n | n$byteValue }
        "Double" => j ~ match { Num[n] => n$doubleValue; _ => (j, "数", at) ~ mismatch }
        "Float"  => j ~ match { Num[n] => n$floatValue; _ => (j, "数", at) ~ mismatch }
        "Unit"   => j ~ match { Null => unit; _ => (j, "null", at) ~ mismatch }
        "Maybe"  => j ~ match { Null => Maybe.Null; _ => (j, 0 ~ t$arg, at) ~ decode ~ Maybe.Value }
        "Seq"    => (j, 0 ~ t$arg, at) ~ decodeAll
        "record" => (j, t, at) ~ decodeRecord
        "enum"   => Json ~ t$same ~ if { j } { (j, t, at) ~ decodeEnum }
        _        => (at + ": 型 " + t + " は JSON から作れません") ~ failure
    } }

    let integer@Json -> String -> Int -> String -> java.math.BigInteger: { j, at, bits, want | j ~ match {
        Num[n] => {
            let b: { (n ~ str ~ java.math.BigDecimal<String>)$toBigIntegerExact } ~ try
            b ~ match { Value[v] => v$bitLength < bits ~ if { v } { (j, want, at) ~ mismatch }; Error[_] => (j, want, at) ~ mismatch }
        }
        _ => (j, want, at) ~ mismatch
    } }

    let decodeAll@Json -> org.crpth.cake.TypeInfo -> String -> Seq: { j, t, at | j ~ match {
        Arr[xs] => xs$mapIndexed { i, x | (x, t, at + "[" + i + "]") ~ decode } ~ collect
        _ => (j, "配列", at) ~ mismatch
    } }

    let decodeRecord@Json -> org.crpth.cake.TypeInfo -> String -> Dyn: { j, t, at |
        Dict ~ t$same ~ if { (j, t, at) ~ decodeDict } {
        Set ~ t$same ~ if { (j, 0 ~ t$arg, at) ~ decodeAll ~ Set.of } {
        ("オブジェクト", j, t, at) ~ decodeFields
        } }
    }
    let decodeDict@Json -> org.crpth.cake.TypeInfo -> String -> Dyn: { j, t, at | j ~ match {
        Obj[fs] => fs$map { k, v | (k, (v, 1 ~ t$arg, at + "." + k) ~ decode) ~ seq } ~ collect ~ { es | (es$map { e | e#0 } ~ collect, es$map { e | e#1 } ~ collect) ~ Dict.zip }
        _ => (j, "オブジェクト", at) ~ mismatch
    } }
    let decodeFields@String -> Json -> org.crpth.cake.TypeInfo -> String -> Dyn: { want, j, t, at | j ~ match {
        Obj[fs] => (t$getFields ~ collect)$map { f |
            let name@String: f$getName ~ str
            let ft@org.crpth.cake.TypeInfo: f$getType
            let here: at + "." + name
            name ~ fs$get ~ match {
                Value[v] => (v, ft, here) ~ decode
                Null => ft$getKind = "Maybe" ~ if { Maybe.Null } { (here + ": ありません（" + ft + "が必要です）") ~ failure }
            }
        } ~ collect ~ t$make
        _ => (j, want, at) ~ mismatch
    } }
    // 名前だけの文字列か、{"type": "名前", …}
    let decodeEnum@Json -> org.crpth.cake.TypeInfo -> String -> Dyn: { j, t, at |
        let name: j ~ match { Str[s] => s; _ => ("type" ~ j$at)$str ? "" }
        let vs: t$getVariants ~ collect
        { v | v$getName = name } ~ vs$find ~ match {
            Value[v] => {
                let vt@org.crpth.cake.TypeInfo: v$getType
                vt$getFields$isEmpty ~ if { #() ~ vt$make } { ("オブジェクト", j, vt, at) ~ decodeFields }
            }
            Null => (at + ": " + t + " のバリアントが必要ですが、" + (name = "" ~ if { j ~ kindOf } { "\"" + name + "\"" }) + "です（" + (", " ~ (vs$map { v | v$getName })$join) + " のどれか）") ~ failure
        }
    }

    // 型を決めずに、ふつうの値にする。null は unit
    let plain@Json -> Dyn: match {
        Null => unit
        Bool[b] => b
        Num[n] => n
        Str[s] => s
        Arr[xs] => xs$map { x | x ~ plain } ~ collect
        Obj[fs] => fs$mapValues { x | x ~ plain }
    }
}

namespace Json {
    // ---------- 読む ----------

    // 書き方の間違いは、行と列の分かる Error になる
    let parse@String -> Result<Json>: { text |
        let c: (text, 0 ~ java.util.concurrent.atomic.AtomicInteger<Int>) ~ Jsons.Reader
        let v: 0 ~ c$value
        c$peek != -1 ~ if { "余分な文字があります" ~ c$fail }
        v
    }

    // 型 t の値として読む。合わないところは、$.items[1].price のような場所の分かる Error になる
    let read@String -> Type<T!> -> Result<T!>: { text, t |
        ((text ~ parse)$get, t ~ org.crpth.cake.TypeInfo.of, "$") ~ Jsons.decode
    }
    // 型 t の値の配列として読む
    let readAll@String -> Type<T!> -> Result<Seq<T!>>: { text, t |
        let info: t ~ org.crpth.cake.TypeInfo.of
        (text ~ parse)$get ~ match {
            Arr[xs] => xs$mapIndexed { i, x | (x, info, "$[" + i + "]") ~ Jsons.decode } ~ collect
            j => (j, "配列", "$") ~ Jsons.mismatch
        }
    }
    // 読んだ Json を、型 t の値にする: (j, Person) ~ Json.to
    let to@Json -> Type<T!> -> Result<T!>: { j, t | (j, t ~ org.crpth.cake.TypeInfo.of, "$") ~ Jsons.decode }

    // ---------- 書く ----------

    // どんな値でも Json にする。レコード、enum、Dict、Set、Seq、T?、数、文字列、true と false
    let of@Dyn -> Json: { v | v ~ Jsons.toJson }
    let write@Dyn -> String: { v |
        let out: unit ~ java.lang.StringBuilder<>
        (out, -1) ~ (v ~ Jsons.toJson)$writeTo
        out$toString
    }
    // 2 文字ずつ字下げして、読みやすくする
    let pretty@Dyn -> String: { v |
        let out: unit ~ java.lang.StringBuilder<>
        (out, 0) ~ (v ~ Jsons.toJson)$writeTo
        out$toString
    }
}
