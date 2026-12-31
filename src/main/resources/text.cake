// 文字列の処理
//
//   use `text`
//   " a b  c "$words                  [a, b, c]
//   8 ~ "りんご"$fit + "|"            幅 8 にそろえる（全角は 2 と数える）
//   (1234567.891, 2) ~ Text.fixed     1,234,567.89
//   "a1b22" ~ ("[0-9]+" ~ Regex.of)$findAll    [1, 22]

namespace Text {
    // 等幅の文字で表示したときの幅。全角は 2、重ねて表示する記号は 0
    let charWidth@Int -> Int: { c |
        let t: (c ~ java.lang.Character.getType<Int>) ~ toInt
        t = 6 || t = 7 || t = 16 ~ if { 0 } {
            (c >= 4352 && c <= 4447) || (c >= 11904 && c <= 42191 && c != 12351) || (c >= 44032 && c <= 55203) || (c >= 63744 && c <= 64255) ||
            (c >= 65072 && c <= 65135) || (c >= 65280 && c <= 65376) || (c >= 65504 && c <= 65510) || (c >= 127744 && c <= 129791) || (c >= 131072 && c <= 262141) ~ if { 2 } { 1 }
        }
    }
    let spaces@Int -> String: { n | n > 0 ~ if { n ~ " "$repeat } { "" } }

    // ---------- 数 ----------

    // 小数点以下を n 桁にし、3 桁ごとに , を付ける（四捨五入）
    let fixed@java.lang.Number -> Int -> String: { x, n | (x, "#,##0" + (n > 0 ~ if { "." + (n ~ "0"$repeat) } { "" })) ~ pattern }
    // 桁区切りを付けない
    let plain@java.lang.Number -> Int -> String: { x, n | (x, "0" + (n > 0 ~ if { "." + (n ~ "0"$repeat) } { "" })) ~ pattern }
    // 0.256 → 25.6%
    let percent@java.lang.Number -> Int -> String: { x, n | (x, "0" + (n > 0 ~ if { "." + (n ~ "0"$repeat) } { "" }) + "%") ~ pattern }
    let pattern@java.lang.Number -> String -> String: { x, p |
        let f: (p, java.util.Locale.ROOT ~ java.text.DecimalFormatSymbols.getInstance<java.util.Locale>) ~ java.text.DecimalFormat
        java.math.RoundingMode.HALF_UP ~ f$setRoundingMode
        // 2.675 のような数を、見た目のとおりに四捨五入する
        ((x ~ str) ~ java.math.BigDecimal<String>) ~ f$format<java.lang.Object>
    }

    // ---------- 表 ----------

    // 行（セルの Seq）の列をそろえた文字列。数は右、それ以外は左に寄せる。列の間は空白 2 つ
    let table@Seq<Seq> -> String: { rows0 |
        let rows: rows0$map { r | r ~ collect } ~ collect
        let columns: (rows$map { r | r$size })$max ? 0
        let widths: 0..<columns ~ collect ~ { is@Seq<Int> | is$map { i | (rows$map { r | i < r$size ~ if { ((r#i) ~ str)$width } { 0 } })$max ? 0 } ~ collect }
        let line@Seq -> String: { r | ("  " ~ (r$mapIndexed { i@Int, v | (widths#i, v) ~ cell })$join)$stripTrailing }
        "\n" ~ (rows$map { r | r ~ line })$join
    }
    let cell<Int, java.lang.Number>: { w, v | w ~ (v ~ str)$fitRight }
    let cell<Int, _>: { w, v | w ~ (v ~ str)$fit }
}

namespace String {
    // ---------- 分ける ----------

    // 空白で区切る。前後の空白や、続いた空白は数えない
    let words: { self | (self ~ ("\\s+" ~ Regex.of)$split)$filter { w | w != "" } ~ collect }
    // 行に分ける（\n と \r\n のどちらでも）
    let rows: { self | "\n" ~ (("\r\n", "\n") ~ self$replaceAll)$splitBy }
    // 最初の sep の前と後。sep がなければ、前は全体で、後は空
    let before: { sep@String, self |
        let i: sep ~ self$indexOf<String>
        i < 0 ~ if { self } { (0, i) ~ self$substring }
    }
    let after: { sep@String, self |
        let i: sep ~ self$indexOf<String>
        i < 0 ~ if { "" } { i + sep$length ~ self$substring<Int> }
    }
    // 前か後ろの決まった文字を外す。付いていなければそのまま
    let dropPrefix: { p@String, self | (p ~ self$startsWith<String>) ~ if { p$length ~ self$substring<Int> } { self } }
    let dropSuffix: { p@String, self | (p ~ self$endsWith) ~ if { (0, self$length - p$length) ~ self$substring } { self } }

    // ---------- 形を変える ----------

    let capitalize: { self | self$isEmpty ~ if { self } { ((0, 1) ~ self$substring)$toUpperCase<> + (1 ~ self$substring<Int>) } }
    let reversed: { self | (self ~ java.lang.StringBuilder<String>)$reverse$toString }
    // 長ければ、… を付けて幅 w に縮める
    let shorten: { w@Int, self |
        self$width <= w ~ if { self } {
            var out: ""
            var full: false
            self$codePoints$toArray ~ for { c@Int |
                let next: out + (c ~ java.lang.Character.toString<Int>)
                full: full || next$width > w - 1
                full ~ if { unit } { out: next; unit }
            }
            out + "…"
        }
    }

    // ---------- 幅をそろえる ----------

    let width: { self |
        var n: 0
        self$codePoints$toArray ~ for { c@Int | n: n + (c ~ Text.charWidth) }
        n
    }
    let fit: { w@Int, self | self + (w - self$width ~ Text.spaces) }            // 左に寄せる
    let fitRight: { w@Int, self | (w - self$width ~ Text.spaces) + self }       // 右に寄せる
    let fitCenter: { w@Int, self |
        let n: w - self$width
        (n / 2 ~ Text.spaces) + self + (n - n / 2 ~ Text.spaces)
    }
}

// 正規表現。書き方は Java と同じ（\ は "\\d" のように 2 つ書く）
let Regex: [source@String, compiled@java.util.regex.Pattern] {
    let of@String -> Self: { s | (s, s ~ java.util.regex.Pattern.compile<String>) ~ Self }          // 書き方の間違いは例外
    let ignoringCase@Self -> Self: { self | ($source, ($source, java.util.regex.Pattern.CASE_INSENSITIVE + java.util.regex.Pattern.UNICODE_CASE) ~ java.util.regex.Pattern.compile) ~ Self }

    // 見つかった部分。groups は ( ) の中身で、使われなかったものは Maybe.Null
    let Match: [text@String, start@Int, end@Int, groups@Seq<String?>] {
        // i 番目の ( ) の中身（1 から）。0 は全体
        let group@Int -> Self -> String: { i, self | i = 0 ~ if { $text } { ($groups#(i - 1)) ? "" } }
        @Show { impl let show: { self | $text } }
    }
    let matchOf@java.util.regex.Matcher -> Match: { m |
        let gs@Seq<String?>: 0..<m$groupCount ~ collect ~ { is@Seq<Int> | is$map { i |
            let g@Dyn: i + 1 ~ m$group<Int>
            g = unit ~ if { Maybe.Null } { g ~ str ~ Maybe.Value }
        } ~ collect }
        (m$group<>, m$start<>, m$end<>, gs) ~ Match
    }

    let matches@String -> Self -> Bool: { s, self | (s ~ $compiled$matcher)$matches }               // 全体が合うか
    let test@String -> Self -> Bool: { s, self | (s ~ $compiled$matcher)$find<> }                   // どこかが合うか
    let find@String -> Self -> Match?: { s, self |                                                  // 最初に合うところ
        let m: s ~ $compiled$matcher
        m$find<> ~ if { m ~ matchOf }
    }
    let findAll@String -> Self -> Seq<Match>: { s, self |
        let m: s ~ $compiled$matcher
        let b: unit ~ Builder
        loop { m$find<> ~ if { m ~ matchOf ~ b$add; true } { false } }
        b$build
    }
    let split@String -> Self -> Seq<String>: { s, self | (s, -1) ~ $compiled$split ~ collect }
    let replace@String -> String -> Self -> String: { with, s, self | (with ~ java.util.regex.Matcher.quoteReplacement) ~ (s ~ $compiled$matcher)$replaceAll<String> }
    // 合ったところを f の値に替える
    let replaceBy@(Match -> String) -> String -> Self -> String: { f, s, self |
        var out: ""
        var at: 0
        s ~ self$findAll ~ for { m |
            out: out + ((at, m$start) ~ s$substring) + (m ~ f)
            at: m$end
        }
        out + (at ~ s$substring<Int>)
    }
}
