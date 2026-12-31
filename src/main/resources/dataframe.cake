use `list`
use `chart`
use `stats`

// 表。titles は列名の Seq、rows は行（セルの Seq）の Seq。
// メソッドは df$name で呼ぶ。新しい表を返すもの（where、sortBy など）は元の表を変えない。
let DataFrame: [titles@Seq<String>, rows@Seq<Seq>] {

    // ---------- 作る ----------

    // CSV の行（1 行目が列名）から作る。lines は Seq か Stream など。空行は読み飛ばす
    let of: { lines |
        let all: lines ~ collect
        (all$size = 0) ~ if { panic { "DataFrame.of: 行がありません" } }
        let titles: ((all#0) ~ parseLine)$map { t | t ~ str } ~ collect
        let body: (1 ~ all$drop)$filter { l | (l$trim = "") ~ not }
        (titles, body$map { l | l ~ parseLine } ~ collect) ~ Self
    }

    // 列名と行から作る
    let fromRows: { titles, rows | ((titles ~ collect)$map { t | t ~ str } ~ collect, rows ~ collect) ~ Self }

    // CSV の 1 行をセルに分ける。"…" の中のカンマは区切りにしない（"" は " 1つ）
    let parseLine: { line |
        let cells: unit ~ Builder
        var cur: ""
        var inStr: false
        line ~ for { ch |
            ch = "\"" ~ if { inStr: inStr ~ not }
            ch = "," && (inStr ~ not) ~ if {
                cur ~ cells$add
                cur: ""
            } { cur: cur + ch }
        }
        cur ~ cells$add
        cells$build$map { e | e ~ parseElement } ~ collect
    }

    // セル: "…" なら中の文字列、Int か Double として読めればその数、それ以外は文字列
    let parseElement: { e |
        let t: e$trim
        let quoted: t$length >= 2 && ("\"" ~ t$startsWith) && ("\"" ~ t$endsWith)
        quoted ~ if {
            ("\"\"", "\"") ~ ((1, t$length - 1) ~ t$substring)$replaceAll
        } ? (t ~ tryInt) ? (t ~ tryDouble) ? t
    }

    // 同じ列名で、行だけ替えた表: rows ~ self$new
    let new: { rows, self | self ~ [rows: rows ~ collect] }

    // ---------- 大きさと取り出し ----------

    let rowCount: { self | $rows$size }
    let columnCount: { self | $titles$size }
    let shape: { self | ($rowCount, $columnCount) ~ seq }   // [行数, 列数]
    let columns: { self | $titles }

    let row: { r, self | $rows#r }                     // r 行目（セルの Seq）
    let column: { c, self | $rows$map { r | r#c } }    // c 列目（値の Seq）
    let get: { c, r, self | ($rows#r)#c }              // c 列 r 行のセル

    let columnIndex: { title, self |
        let i: title ~ $titles$indexOf
        (i < 0) ~ if { panic { "列がありません: " + title } }
        i
    }
    let col: { title, self | (title ~ $columnIndex) ~ $column }
    let getBy: { title, r, self |
        let c: title ~ $columnIndex
        (r ~ $row)#c
    }

    let head: { n, self | (n ~ $rows$take) ~ $new }
    let tail: { n, self | (n ~ $rows$takeLast) ~ $new }

    // ---------- 列 ----------

    // 列を選ぶ（列名 1つか、列名の Seq）
    let select: { nameOrNames, self |
        let names: nameOrNames ~ Seq.caseSingle
        let idx: names$map { t | t ~ self$columnIndex } ~ collect
        (names ~ collect, $rows$map { r | idx$map { i | r#i } ~ collect } ~ collect) ~ Self
    }

    // 列を除く
    let dropColumns: { nameOrNames, self |
        let names: nameOrNames ~ Seq.caseSingle
        let keep: $titles$filter { t | (t ~ names$contains) ~ not }
        keep ~ self$select
    }

    let rename: { from, to, self |
        let i: from ~ $columnIndex
        self ~ [titles: (i, to) ~ $titles$set]
    }

    // 列 title の値を f で変える
    let mapColumn: { title, f, self |
        let i: title ~ $columnIndex
        ($rows$map { r | (i, (r#i) ~ f) ~ r$set }) ~ $new
    }

    // 列を足す（値の Seq）
    let addColumn: { title, values, self |
        let rows2: $rows$mapIndexed { i, r | (values#i) ~ r$append }
        ((title ~ $titles$append), rows2 ~ collect) ~ Self
    }

    // 各行から計算した列を足す。f は「列名 → その行の値」の関数を受け取る
    //   ("total", { cell | ("price" ~ cell) * ("qty" ~ cell) }) ~ df$withColumn
    let withColumn: { title, f, self |
        let ts: $titles
        let values: $rows$map { r | { name | let k: name ~ ts$indexOf; r#k } ~ f }
        (title, values) ~ self$addColumn
    }

    // ---------- 行 ----------

    let where: { pred, self | (pred ~ $rows$filter) ~ $new }        // pred は行（セルの Seq）を受け取る
    let whereColumn: { title, pred, self |
        let i: title ~ $columnIndex
        { r | (r#i) ~ pred } ~ $where
    }

    let addRow: { newRow, self | (newRow ~ $rows$append) ~ $new }
    let concatRows: { other, self | (other$rows ~ $rows$concat) ~ $new }

    let sortBy: { title, self |
        let i: title ~ $columnIndex
        ({ r | r#i } ~ $rows$sortBy) ~ $new
    }
    let sortByDesc: { title, self |
        let i: title ~ $columnIndex
        ({ r | r#i } ~ $rows$sortByDesc) ~ $new
    }

    // ---------- 集計 ----------

    let sum: { title, self | (title ~ $col)$sum }
    let mean: { title, self | (title ~ $col)$mean }
    let min: { title, self | (title ~ $col)$min }
    let max: { title, self | (title ~ $col)$max }
    let unique: { title, self | (title ~ $col)$distinct }

    // 列 title の値ごとの行数: [title, count] の表
    let countBy: { title, self |
        let i: title ~ $columnIndex
        ((title, "count") ~ seq, { r | r#i } ~ $rows$countBy) ~ Self
    }

    // keyTitle の値ごとに、valueTitle の値の Seq を agg でまとめる: [keyTitle, valueTitle] の表
    //   ("city", "price", Seq.mean) ~ df$groupBy
    let groupBy: { keyTitle, valueTitle, agg, self |
        let k: keyTitle ~ $columnIndex
        let v: valueTitle ~ $columnIndex
        let groups: { r | r#k } ~ $rows$groupBy
        ((keyTitle, valueTitle) ~ seq, groups$map { g | ((g#0), (((g#1)$map { r | r#v }) ~ agg) ? "") ~ seq } ~ collect) ~ Self
    }

    // 数の列の基本統計: [stat, title] の表（count, sum, mean, min, max）
    let describe: { title, self |
        let s: (title ~ $col)$stats
        let names: ("count", "sum", "mean", "min", "max") ~ seq
        (("stat", title) ~ seq, names$mapIndexed { i, n | (n, s#i) ~ seq } ~ collect) ~ Self
    }

    // ---------- 相関と回帰（stats.cake）----------

    // 2 つの列の相関係数: ("price", "qty") ~ df$correlation
    let correlation: { x, y, self | (x ~ $col, y ~ $col) ~ Stats.correlation }

    // 列 y を、列 x で説明する回帰。x が列名 1 つなら単回帰、列名の Seq なら重回帰
    let regress: { x, y, self |
        let xs: x ~ Seq.caseSingle ~ collect
        (xs, xs$map { t | t ~ self$col } ~ collect, y, y ~ self$col) ~ Stats.fit
    }

    // ---------- グラフと表の画像（chart.cake）----------
    // どれもグラフ（表）を返す。~ ("…" ~ Chart.title) ~ ("out.png" ~ Chart.save) のように続ける。
    // y は列名 1つか、列名の Seq（系列ごとに色を変え、凡例を付ける）

    let seriesChart: { kind, x, y, self |
        let ys: y ~ Seq.caseSingle
        let c0: x ~ ((x ~ $col) ~ (kind ~ Chart.new)$categories)$xLabel
        let c: (c0, { c, t | (t, t ~ $col) ~ c$series }) ~ ys$fold
        (ys$size = 1) ~ if { (ys#0) ~ c$yLabel } { c }
    }

    let barChart: { x, y, self | ("bar", x, y) ~ self$seriesChart }       // 棒（x の値ごと）
    let lineChart: { x, y, self | ("line", x, y) ~ self$seriesChart }     // 折れ線
    let areaChart: { x, y, self | ("area", x, y) ~ self$seriesChart }     // 面

    // 散布図: y は列名 1つか列名の Seq（x は共通）
    let scatterChart: { x, y, self |
        let ys: y ~ Seq.caseSingle
        let xs: x ~ $col
        let c: (x ~ ("scatter" ~ Chart.new)$xLabel, { c, t | (t, xs, t ~ $col) ~ c$points }) ~ ys$fold
        (ys$size = 1) ~ if { (ys#0) ~ c$yLabel } { c }
    }

    // ヒストグラム: 列の値の分布（bins が 0 なら区間の数は自動）
    let histogram: { title, bins, self | title ~ ((title ~ $col, bins) ~ Chart.histogram)$xLabel }

    // ドーナツ: x の値ごとの y の割合（同じ x が複数あれば合計する）
    let pieChart: { x, y, self |
        let g: (x, y, { vs | vs$sum }) ~ self$groupBy
        (y, y ~ g$col) ~ (((x ~ g$col)$map { v | v ~ str }) ~ ("pie" ~ Chart.new)$categories)$series
    }

    // 表の画像
    let tableImage: { self | ($titles, $rows) ~ Chart.table }

    // ---------- 書き出す ----------

    let csvCell: { v |
        let s: v ~ str
        ("," ~ s$contains) || ("\"" ~ s$contains) ~ if {
            "\"" + (("\"", "\"\"") ~ s$replaceAll) + "\""
        } ? s
    }

    // CSV の行の Seq（1 行目が列名）
    let toCsv: { self |
        let line: { cells | "," ~ (csvCell ~ cells$map)$join }
        ($titles ~ line) ~ (line ~ $rows$map)$prepend
    }

    let writeCsv: { path, self |
        (path, $toCsv) ~ IO.writeLines
        self
    }

    // 表示用に幅 w にそろえる（数は右寄せ、それ以外は左寄せ）
    let padCell<java.lang.Number, Int>: { v, w | w ~ (v ~ str)$padStart }
    let padCell<_, Int>: { v, w | w ~ (v ~ str)$padEnd }

    // 列をそろえて表示する
    let show: { self |
        let all: $titles ~ $rows$prepend
        let widths: $titles$mapIndexed { i, t | (all$map { r | ((r#i) ~ str)$length })$max ? 0 } ~ collect
        let cell: { i, v | (v, widths#i) ~ padCell }
        let line: { cells | ("  " ~ (cell ~ cells$mapIndexed)$join) ~ outln }
        line ~ all$each
        ("(" + $rowCount + " 行 × " + $columnCount + " 列)") ~ outln
        self
    }
}
