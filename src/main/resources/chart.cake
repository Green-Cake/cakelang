// グラフと表の画像（PNG など）。Java2D（java.awt）を Cake から直接呼んで描く。
//
// 作り方は 2 通り。
//   ・DataFrame から: ("city", "sales") ~ df$barChart、df$tableImage など（dataframe.cake）
//   ・Seq から:       (("A", "B", "C") ~ seq, (3, 5, 2) ~ seq) ~ Chart.bar
//
// 設定はどれも「値…, グラフ」の順に受け取り、新しいグラフを返す（元のグラフは変わらない）ので、~ でつなげられる。
//   ("city", "sales") ~ df$barChart ~ ("都市別の売上" ~ Chart.title) ~ ("sales.png" ~ Chart.save)
//
// 種類: bar（棒）、line（折れ線）、area（面）、scatter（散布図）、histogram（ヒストグラム）、pie（ドーナツ）
//
// しくみ
//   IImage     … グラフと表に共通の trait（見た目の設定 style、タイトル、画像の作成と書き出し）
//   ChartImage … グラフ（種類は enum ChartKind。描き方は match で分ける）
//   TableImage … 表
//   設定はレコード（Style、Look、TableLook）のフィールドに Maybe で持ち、r ~ [x: v] のコピーで変える

use java.awt.BasicStroke
use java.awt.Color
use java.awt.Font
use java.awt.Graphics2D
use java.awt.GraphicsEnvironment
use java.awt.RenderingHints
use java.awt.geom.*
use java.awt.image.BufferedImage
use java.io.ByteArrayOutputStream
use java.io.File
use java.text.DecimalFormat
use java.text.DecimalFormatSymbols
use java.util.Locale

// 画面のない環境（サーバーや CI）でも描けるように（AWT を使い始める前に設定する）
(("java.awt.headless" ~ java.lang.System.getProperty) = unit) ~ if { ("java.awt.headless", "true") ~ java.lang.System.setProperty }

namespace Plot {

    let M: java.lang.Math

    // ---------- 数 ----------

    // セルの値を数に（数でなければ Maybe.Null）
    let num<Int>: { v | v ~ toDouble ~ Maybe.Value }
    let num<Double>: { v | v ~ Maybe.Value }
    let num<String>: { v | v$trim ~ tryDouble }
    let num<_>: { v | Maybe.Null }

    let isNum: { v | ((v, Int) ~ is) || ((v, Double) ~ is) }

    // Maybe が値を持つか / 値の Seq（0 個か 1 個。flatMap で値だけを集めるため）
    let has: { m | m ~ match { Value[_] => true; Null => false } }
    let vals: { m | m ~ match { Value[x] => x ~ seq; Null => seq } }
    // vs の k 番目（なければ Maybe.Null）
    let at: { k, vs | k < vs$size ~ if { vs#k } { Maybe.Null } }

    // 値に合わせた小数点以下の桁数（最大 maxD 桁）
    let autoDecimals: { v, maxD |
        let ok: { k |
            let m: (10, k) ~ M.pow
            ((((v * m) ~ M.rint) / m - v) ~ M.abs) < 0.000000001 * ((1.0, v ~ M.abs) ~ M.max)
        }
        (ok ~ (0..maxD)$find) ? maxD
    }

    let symbols: Locale.ROOT ~ DecimalFormatSymbols

    // 桁区切り付きの数の表示（decimals 桁）
    let fmt: { v, decimals |
        let pattern: "#,##0" + ((decimals > 0) ~ if { "." + (decimals ~ "0"$repeat) } { "" })
        let df: (pattern, symbols) ~ DecimalFormat
        (v ~ toDouble) ~ df$format
    }
    // 小数点以下は値に合わせて最大 maxD 桁
    let fmtAuto: { v, maxD | (v, (v, maxD) ~ autoDecimals) ~ fmt }

    // 見やすい目盛り（1, 2, 2.5, 5 × 10^k の刻み）
    let Ticks: [lo@Double, hi@Double, step@Double] {
        let values: { self |
            let n: (($hi - $lo) / $step) ~ round
            (0..n)$map { k |
                let v: $lo + k * $step
                (v ~ M.abs) < $step * 0.000000001 ~ if { 0.0 } { v }
            } ~ collect
        }
        // 目盛りの数に要る小数点以下の桁数
        let decimals: { self |
            let d0: (0, -((($step ~ M.log10) + 0.000000001) ~ M.floor) ~ toInt) ~ M.max
            let sc: $step * ((10, d0) ~ M.pow)
            ((sc - (sc ~ M.rint)) ~ M.abs) > 0.000001 ~ if { d0 + 1 } { d0 }
        }
        let label: { v, self | (v, $decimals) ~ fmt }
        // 値 → 画面の位置（a が lo、b が hi に対応）
        let scale: { a, b, v, self | a + (v - $lo) / ($hi - $lo) * (b - a) }
    }

    let niceTicks: { min0, max0, target |
        var lo@Double: min0 ~ toDouble
        var hi@Double: max0 ~ toDouble
        lo = hi ~ if {
            lo = 0.0 ~ if { hi: 1.0 } { lo: lo - (lo ~ M.abs) * 0.5; hi: hi + (hi ~ M.abs) * 0.5 }
        }
        let raw: (hi - lo) / target
        let mag: (10, (raw ~ M.log10) ~ M.floor) ~ M.pow
        let step: ({ s | s >= raw } ~ ({ s | s * mag } ~ #(1.0, 2.0, 2.5, 5.0, 10.0)$map)$find) ? (10.0 * mag)
        (((lo / step + 0.000000001) ~ M.floor) * step, ((hi / step - 0.000000001) ~ M.ceil) * step, step) ~ Ticks
    }

    // ---------- 色 ----------

    let rgb: { hex | ((hex, 16) ~ java.lang.Integer.parseInt)$get ~ Color }
    let alpha: { c, a | (c$getRed, c$getGreen, c$getBlue, a) ~ Color }
    let mix: { a, b, t0 |
        let t: (0.0, (1.0, t0) ~ M.min) ~ M.max
        let ch: { x, y | (x + (y - x) * t) ~ toInt }
        ((a$getRed, b$getRed) ~ ch, (a$getGreen, b$getGreen) ~ ch, (a$getBlue, b$getBlue) ~ ch) ~ Color
    }
    let luminance: { c | (0.2126 * c$getRed + 0.7152 * c$getGreen + 0.0722 * c$getBlue) / 255.0 }

    // ---------- 文字 ----------

    // max ピクセルに入らなければ末尾を … にする
    let ellipsize: { s, fm, max |
        (s ~ fm$stringWidth) <= max ~ if { s } {
            var t: s
            loop {
                t: (0, t$length - 1) ~ t$substring
                t$length > 0 && ((t + "…") ~ fm$stringWidth) > max
            }
            t + "…"
        }
    }

    // 日本語を表示できるフォント（見つかった最初のもの）
    let defaultFamily: cache { u |
        let names: (unit ~ GraphicsEnvironment.getLocalGraphicsEnvironment)$getAvailableFontFamilyNames
        let wanted: ("Yu Gothic UI", "Yu Gothic", "Meiryo UI", "Meiryo", "Hiragino Sans", "Hiragino Kaku Gothic ProN", "Noto Sans CJK JP", "Noto Sans JP", "Source Han Sans JP", "IPAexGothic", "IPAGothic", "TakaoGothic") ~ seq
        ({ n | n ~ names$contains } ~ wanted$find) ? "SansSerif"
    }

    // ---------- テーマ ----------

    let Theme: [surface@_, text@_, textSub@_, grid@_, axis@_, headerBg@_, stripe@_, series@Seq, seqLow@_, seqHigh@_] {
        // i 番目の系列の色（8色を順に使う）
        let color: { k, self | $series#(k % $series$size) }
    }

    let themeOf: { base, series, low, high |
        let c: base$map { h | h ~ rgb } ~ collect
        (c#0, c#1, c#2, c#3, c#4, c#5, c#6, series$map { h | h ~ rgb } ~ collect, low ~ rgb, high ~ rgb) ~ Theme
    }
    let light: (("ffffff", "191919", "666666", "e8e8e8", "b5b5b5", "f2f2f2", "fafafa") ~ seq, ("257de0", "f47230", "00b894", "f2a600", "ee7fac", "008a17", "6a4ce2", "ec4647") ~ seq, "eaf2fc", "1a5fb4") ~ themeOf
    let dark: (("191919", "efefef", "9c9c9c", "2e2e2e", "555555", "262626", "1f1f1f") ~ seq, ("338ced", "e76624", "00a888", "d28e05", "e24d8b", "0aac23", "9887ef", "eb6263") ~ seq, "1e2a38", "5aa2f0") ~ themeOf
    let themeNamed: { name |
        name$toLowerCase ~ match {
            "light" => light
            "dark" => dark
            _ => { ("テーマは \"light\" か \"dark\" です: " + name) } ~ panic
        }
    }

    // ---------- 描く道具（Graphics2D とテーマとフォント）----------

    let Pen: [g@Graphics2D, theme@_, family@String] {

        // アンチエイリアスなどを有効にする
        let setup: { self |
            (RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON) ~ $g$setRenderingHint
            (RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON) ~ $g$setRenderingHint
            (RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON) ~ $g$setRenderingHint
            (RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE) ~ $g$setRenderingHint
            (RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY) ~ $g$setRenderingHint
            self
        }

        // フォントを設定し、その FontMetrics を返す
        let font: { size, bold, self |
            let base: ($family, bold ~ if { 1 } { 0 }, 1) ~ Font
            // Int のままだと deriveFont(int style) になるので、大きさは Float で渡す
            ((size ~ toFloat) ~ base$deriveFont) ~ $g$setFont
            $g$getFontMetrics
        }

        let color: { c, self | c ~ $g$setColor }
        let fill: { shape, self | shape ~ $g$fill }
        let draw: { shape, self | shape ~ $g$draw }
        let stroke: { w, self | ((w, 1, 1) ~ BasicStroke) ~ $g$setStroke }

        // (x, y) を基線の左端にして文字を書く
        let text: { s, x, y, self | (s, x, y) ~ $g$drawString }

        // (cx, cy) を中心に angle（ラジアン）回して block を描く
        let rotated: { angle, cx, cy, block, self |
            let t: $g$getTransform
            (angle, cx, cy) ~ $g$rotate
            unit ~ block
            t ~ $g$setTransform
        }

        let line: { x1, y1, x2, y2, self |
            ((x1, y1, x2, y2) ~ Line2D.Double) ~ $g$draw
        }
        let rect: { x, y, w, h, self |
            ((x, y, w, h) ~ Rectangle2D.Double) ~ $g$fill
        }
        let roundRect: { x, y, w, h, r, self |
            ((x, y, w, h, r, r) ~ RoundRectangle2D.Double) ~ $g$fill
        }
        let ellipse: { x, y, w, h, self |
            ((x, y, w, h) ~ Ellipse2D.Double) ~ $g$fill
        }

        // 点（周りに背景色の 2px の輪）
        let dot: { x, y, size, c, self |
            $theme$surface ~ $color
            (x - size / 2 - 2, y - size / 2 - 2, size + 4, size + 4) ~ $ellipse
            c ~ $color
            (x - size / 2, y - size / 2, size, size) ~ $ellipse
        }

        // 文字を x の中央にそろえて書く
        let centered: { s, cx, y, fm, self | (s, cx - (s ~ fm$stringWidth) / 2.0, y) ~ $text }
        // 文字を x の右端にそろえて書く
        let rightAligned: { s, rx, y, fm, self | (s, rx - (s ~ fm$stringWidth), y) ~ $text }

        // 横の文字（x 軸の名前など）を下端に合わせて書く
        let axisLabel: { s, cx, bottom, self |
            let fm: (12.5, false) ~ $font
            $theme$textSub ~ $color
            (s, cx, bottom - fm$getDescent, fm) ~ $centered
        }
        // 縦の文字（y 軸の名前）
        let yAxisLabel: { s, x, cy, self |
            let fm: (12.5, false) ~ $font
            $theme$textSub ~ $color
            (-M.PI / 2, x, cy, { u | (s, x, cy + fm$getAscent / 2.0, fm) ~ $centered }) ~ $rotated
        }
    }

    // 点の列 [[x, y], …] を結ぶ道
    let path: { pts |
        let p: 1 ~ Path2D.Double
        var first: true
        pts ~ for { pt |
            first ~ if { (pt#0, pt#1) ~ p$moveTo } { (pt#0, pt#1) ~ p$lineTo }
            first: false
        }
        p
    }

    // 端だけ丸い棒（値の側を 4px 丸め、基線の側は四角）
    let bar: { x, w, yValue, yBase, roundEnd |
        let top: (yValue, yBase) ~ M.min
        let hgt: (yBase - yValue) ~ M.abs
        (roundEnd ~ not) || hgt < 1 ~ if {
            ((x, top, w, (hgt, 0.0) ~ M.max) ~ Rectangle2D.Double)
        } {
            let r: (4.0, (w / 2.0, hgt) ~ M.min) ~ M.min
            let p: 1 ~ Path2D.Double
            let x0: x
            let x1: x + w
            let b: (yBase)
            (yValue <= yBase) ~ if {
                // 上向き
                (x0, b) ~ p$moveTo
                (x0, top + r) ~ p$lineTo
                (x0, top, x0 + r, top) ~ p$quadTo
                (x1 - r, top) ~ p$lineTo
                (x1, top, x1, top + r) ~ p$quadTo
                (x1, b) ~ p$lineTo
            } {
                // 下向き（負の値）
                let e: top + hgt
                (x0, b) ~ p$moveTo
                (x0, e - r) ~ p$lineTo
                (x0, e, x0 + r, e) ~ p$quadTo
                (x1 - r, e) ~ p$lineTo
                (x1, e, x1, e - r) ~ p$quadTo
                (x1, b) ~ p$lineTo
            }
            p$closePath
            p
        }
    }
}

// ============================================================
// 設定と、グラフ・表に共通の trait
// ============================================================

// 見た目の設定（Null は既定のまま）
let Style: [
    title@String?, subtitle@String?,
    width@Int?, height@Int?,       // 論理ピクセル
    theme@_, scale@Double, family@String?
]
let defaultStyle: (Maybe.Null, Maybe.Null, Maybe.Null, Maybe.Null, Plot.light, 2.0, Maybe.Null) ~ Style

let IImage: trait {
    // 見た目の設定（フィールドで実装する）と、設定を変えたコピー
    let style@Style
    let withStyle@Style -> Self -> Self
    // 画像の大きさ [幅, 高さ]（論理ピクセル）と、描く処理
    let measure@_ -> Self -> Seq
    let paint@_ -> _ -> _ -> Self -> Unit

    // ---------- 共通の設定 ----------
    let title: { t, self | (self$style ~ [title: t ~ str]) ~ self$withStyle }
    let subtitle: { t, self | (self$style ~ [subtitle: t ~ str]) ~ self$withStyle }
    let width: { w, self | (self$style ~ [width: w ~ toInt]) ~ self$withStyle }
    let height: { h, self | (self$style ~ [height: h ~ toInt]) ~ self$withStyle }
    let size: { w, h, self | (self$style ~ [width: w ~ toInt, height: h ~ toInt]) ~ self$withStyle }
    let theme: { name, self | (self$style ~ [theme: name ~ Plot.themeNamed]) ~ self$withStyle }     // "light" か "dark"
    let scale: { r, self | (self$style ~ [scale: r ~ toDouble]) ~ self$withStyle }                  // 画素の倍率（既定 2）
    let font: { family, self | (self$style ~ [family: family ~ str]) ~ self$withStyle }

    // ---------- 描く ----------

    // 1 行の見出し（タイトルか副題）を描き、使った高さを返す。なければ 0
    let headLine: { line, size, bold, ink, pen, x, y, maxW, self |
        line ~ match {
            Value[t] => {
                let fm: (size, bold) ~ pen$font
                ink ~ pen$color
                ((t, fm, maxW) ~ Plot.ellipsize, x, y + fm$getAscent) ~ pen$text
                fm$getHeight + 2
            }
            _ => 0
        }
    }

    // タイトルと副題を描き、その下の y を返す
    let paintTitle: { pen, x, y, maxW, self |
        let h1: (self$style$title, 18, true, pen$theme$text, pen, x, y, maxW) ~ self$headLine
        let h2: (self$style$subtitle, 13, false, pen$theme$textSub, pen, x, y + h1, maxW) ~ self$headLine
        h1 + h2 > 0 ~ if { y + h1 + h2 + 10 } { y }
    }

    let titleHeight: { pen, self |
        let h1: (self$style$title ~ Plot.has) ~ if { ((18, true) ~ pen$font)$getHeight + 2 } { 0 }
        let h2: (self$style$subtitle ~ Plot.has) ~ if { ((13, false) ~ pen$font)$getHeight + 2 } { 0 }
        h1 + h2 > 0 ~ if { h1 + h2 + 10 } { 0 }
    }

    // 画像（java.awt.image.BufferedImage）を作る
    let render: { self |
        let th: self$style$theme
        let family: self$style$family ? (unit ~ Plot.defaultFamily)
        let ratio: self$style$scale
        let probe: (1, 1, BufferedImage.TYPE_INT_ARGB) ~ BufferedImage
        let pp: (probe$createGraphics, th, family) ~ Plot.Pen
        pp$setup
        let wh: pp ~ self$measure
        pp$g$dispose
        let w: wh#0
        let h: wh#1
        let img: ((w * ratio, 1) ~ Plot.M.max ~ toInt, (h * ratio, 1) ~ Plot.M.max ~ toInt, BufferedImage.TYPE_INT_RGB) ~ BufferedImage
        let pen: (img$createGraphics, th, family) ~ Plot.Pen
        pen$setup
        (ratio, ratio) ~ pen$g$scale
        th$surface ~ pen$color
        (0, 0, w, h) ~ pen$rect
        (pen, w, h) ~ self$paint
        pen$g$dispose
        img
    }

    // ファイルに書き出す。形式は拡張子で決める（png、jpg、gif、bmp。なければ png を付ける）。書いたパスを返す
    let save: { path, self |
        let p0: path ~ str
        let dot: "." ~ p0$lastIndexOf
        let sep: (("/" ~ p0$lastIndexOf), ("\\" ~ p0$lastIndexOf)) ~ Plot.M.max
        let ext: dot > sep ~ if { ((dot + 1) ~ p0$substring)$toLowerCase } { "" }
        let p: ext = "" ~ if { p0 + ".png" } { p0 }
        let format: ext ~ match {
            "" => "png"
            "png" => "png"
            "jpg" => "jpg"
            "jpeg" => "jpg"
            "gif" => "gif"
            "bmp" => "bmp"
            _ => { "書き出せない形式です: ." + ext + "（png、jpg、gif、bmp）" } ~ panic
        }
        let file: p ~ File
        let dir: file$getAbsoluteFile$getParentFile
        dir != unit ~ if { dir$mkdirs }
        let ok: ((self$render, format, file) ~ javax.imageio.ImageIO.write)$get
        ok ~ if { p } { panic { "画像を書き出せませんでした: " + p } }
    }

    // PNG のバイト列
    let toPng: { self |
        let o: unit ~ ByteArrayOutputStream
        ((self$render, "png", o) ~ javax.imageio.ImageIO.write)$get
        o$toByteArray
    }
}

// ============================================================
// グラフ
// ============================================================

let ChartKind: enum {
    Bar
    Line
    Area
    Scatter
    Histogram
    Pie
}

let Series: [name@String, values@Seq<Double?>]          // values は Double? の列（値のない所は Null）
let Points: [name@String, xs@Seq, ys@Seq]      // 散布図の点
let RefLine: [intercept@Double, slope@Double]  // 散布図に重ねる直線 y = intercept + slope * x
let Pt: [x@Double, y@Double, low@Double]       // 折れ線・面の点（low は面の下端）

// グラフの設定（Null は既定のまま）
let Look: [
    xLabel@String?, yLabel@String?,
    stacked@Bool, labels@Bool, horizontal@Bool,
    yMin@Double?, yMax@Double?, bins@Int?
]
let defaultLook: (Maybe.Null, Maybe.Null, false, false, false, Maybe.Null, Maybe.Null, Maybe.Null) ~ Look

// グラフのデータ（種類によって使うものが違う）
let ChartData: [categories@Seq<String>, series@Seq<Series>, points@Seq<Points>, values@Seq<Double>, lines@Seq<RefLine>]

let ChartImage: [kind@_, impl<IImage> style@Style, look@Look, data@ChartData] {

    @IImage {
        impl let withStyle: { st, self | self ~ [style: st] }
        impl let measure: { pen, self | ($style$width ? 800, $style$height ? 500) ~ seq }
        impl let paint: { pen, w, h, self |
            let top: (pen, 24, 20, w - 48) ~ $paintTitle
            $kind ~ match {
                Pie => (pen, w, h, top) ~ $paintPie
                Histogram => (pen, w, h, top) ~ $paintHistogram
                _ => (pen, w, h, top) ~ $paintAxes
            }
            unit
        }
    }

    // ---------- データ ----------

    let categories: { xs, self | self ~ [data$categories: (xs ~ collect)$map { v | v ~ str } ~ collect] }
    // 名前の付いた値の列（bar / line / area / pie）
    let series: { name, vs, self |
        let s: (name ~ str, (vs ~ collect)$map { v | v ~ Plot.num } ~ collect) ~ Series
        self ~ [data: $data ~ [series: s ~ $data$series$append]]
    }
    // 名前の付いた点の列（scatter）。x か y が数でない点は除く
    let points: { name, xs, ys, self |
        let pairs: (ys ~ collect) ~ (xs ~ collect)$zip
        let ok: { p | (p#0 ~ Plot.num ~ Plot.has) && (p#1 ~ Plot.num ~ Plot.has) } ~ pairs$filter
        let ps: (name ~ str, ok$map { p | (p#0 ~ Plot.num) ? 0.0 } ~ collect, ok$map { p | (p#1 ~ Plot.num) ? 0.0 } ~ collect) ~ Points
        self ~ [data: $data ~ [points: ps ~ $data$points$append]]
    }
    // 直線 y = a + b * x を重ねる（scatter）
    let refLine: { a, b, self | self ~ [data$lines: ((a ~ toDouble, b ~ toDouble) ~ RefLine) ~ $data$lines$append] }
    // ヒストグラムの値
    let values: { vs, self | self ~ [data$values: (vs ~ collect)$flatMap { v | v ~ Plot.num ~ Plot.vals } ~ collect] }

    // ---------- 見た目 ----------

    let xLabel: { t, self | self ~ [look$xLabel: t ~ str] }
    let yLabel: { t, self | self ~ [look$yLabel: t ~ str] }
    let stacked: { on, self | self ~ [look$stacked: on] }          // 棒・面を積み上げる
    let labels: { on, self | self ~ [look$labels: on] }            // 値を書き添える
    let horizontal: { on, self | self ~ [look$horizontal: on] }    // 横向きの棒
    let yRange: { lo, hi, self | self ~ [look$yMin: lo ~ toDouble, look$yMax: hi ~ toDouble] }
    let bins: { n, self | self ~ [look$bins: (1, (200, n ~ toInt) ~ Plot.M.min) ~ Plot.M.max] }

    // ============================================================
    // 描画
    // ============================================================

    let allSeries: { self | $data$series }
    let isLine: { self | $kind = ChartKind.Line }

    // 名前の付いた軸のための余白
    let labelSpace: { label, self | (label ~ Plot.has) ~ if { 22 } { 0 } }
    // 横の軸の名前（あれば下端に書く）と、縦の軸の名前
    let paintXName: { pen, label, cx, h, self | label ~ match { Value[t] => (t, cx, h - 24) ~ pen$axisLabel; _ => unit } }
    let paintYName: { pen, label, cy, self | label ~ match { Value[t] => (t, 32, cy) ~ pen$yAxisLabel; _ => unit } }
    // 項目の名前（足りない分は番号）。n は値の数と多い方
    let categoryNames: { self |
        let cs: $data$categories
        let n: (cs$size, ($allSeries$map { s | s$values$size })$max ? 0) ~ Plot.M.max
        (0..<n)$map { k | k < cs$size ~ if { cs#k } { (k + 1) ~ str } } ~ collect
    }

    // 凡例: 色の印と名前を横に並べる（はみ出したら折り返す）。下端の y を返す
    let paintLegend: { pen, names, x0, y0, maxW, self |
        let fm: (12.5, false) ~ pen$font
        let rowH: fm$getHeight + 4
        var x: x0
        var y: y0
        names$size ~ repeat { k |
            let name: names#k
            let itemW: 12 + 6 + (name ~ fm$stringWidth) + 18
            x > x0 && x + itemW > x0 + maxW ~ if { x: x0; y: y + rowH }
            (k ~ pen$theme$color) ~ pen$color
            (x, y + (rowH - 12) / 2.0 - 1, 12, 12, 4) ~ pen$roundRect
            pen$theme$text ~ pen$color
            (name, x + 18, y + fm$getAscent + 1) ~ pen$text
            x: x + itemW
        }
        y + rowH
    }

    // 値の範囲 [lo, hi]（積み上げなら合計）
    let valueRange: { includeZero, n, self |
        let ss: $allSeries
        let stackedNow: $look$stacked && ($isLine ~ not)
        let all: stackedNow ~ if {
            (0..<n)$flatMap { k |
                let vs: ss$flatMap { s | (k, s$values) ~ Plot.at ~ Plot.vals }
                (({ v | v > 0 } ~ vs$filter)$sum, ({ v | v < 0 } ~ vs$filter)$sum) ~ seq
            } ~ collect
        } { ss$flatMap { s | Plot.vals ~ s$values$flatMap } ~ collect }
        var lo: (all$min ? 0.0) ~ toDouble
        var hi: (all$max ? 1.0) ~ toDouble
        includeZero ~ if { lo: (lo, 0.0) ~ Plot.M.min; hi: (hi, 0.0) ~ Plot.M.max }
        ($look$yMin ? lo, $look$yMax ? hi) ~ seq
    }

    // 値の軸（左の目盛りと横の補助線）
    let paintValueAxis: { pen, ticks, left, right, yOf, self |
        let fm: (12, false) ~ pen$font
        ticks$values ~ for { v |
            let y: v ~ yOf
            ((v = 0.0) ~ if { pen$theme$axis } { pen$theme$grid }) ~ pen$color
            1 ~ pen$stroke
            (left, y, right, y) ~ pen$line
            pen$theme$textSub ~ pen$color
            (v ~ ticks$label, left - 8, y + fm$getAscent / 2.0 - 1, fm) ~ pen$rightAligned
        }
    }

    let yTickWidth: { pen, ticks, self |
        let fm: (12, false) ~ pen$font
        ((ticks$values$map { v | (v ~ ticks$label) ~ fm$stringWidth })$max) ? 0
    }

    // x の項目名。入りきらなければ斜めにし、それでも多ければ間引く。必要な高さを返す（draw が false なら測るだけ）
    let categoryLabels: { pen, labels, xs, band, y, draw, self |
        let fm: (12, false) ~ pen$font
        (labels$size = 0) ~ if { 0 } {
            let widest: ((labels$map { s | s ~ fm$stringWidth })$max) ? 0
            let rotate: widest > band - 6
            let maxLen: 110
            let angle: Plot.M.PI / 5
            let step: rotate ~ if { (1, ((fm$getHeight + 2) / band) ~ Plot.M.ceil ~ toInt) ~ Plot.M.max } { 1 }
            draw ~ if {
                pen$theme$textSub ~ pen$color
                labels$size ~ repeat { k |
                    ((k % step) = 0) ~ if {
                        let s: (labels#k, fm, maxLen) ~ Plot.ellipsize
                        let x: xs#k
                        rotate ~ if {
                            (-angle, x, y + 8, { u | (s, x, y + 8 + fm$getAscent / 2.0, fm) ~ pen$rightAligned }) ~ pen$rotated
                        } { (s, x, y + fm$getAscent + 6, fm) ~ pen$centered }
                    }
                }
            }
            rotate ~ if { (((widest, maxLen) ~ Plot.M.min) * (angle ~ Plot.M.sin) + fm$getHeight + 8) ~ toInt } { fm$getHeight + 8 }
        }
    }

    // ---------- 軸のあるグラフ（棒・折れ線・面・散布図）----------

    let paintAxes: { pen, w, h, top0, self |
        let isScatter: $kind = ChartKind.Scatter
        let names: isScatter ~ if { $data$points$map { p | p$name } ~ collect } { $allSeries$map { s | s$name } ~ collect }
        let top: (names$size >= 2) ~ if { ((pen, names, 24, top0, w - 48) ~ $paintLegend) + 6 } { top0 }
        isScatter ~ if { (pen, w, h, top) ~ $paintScatter } {
            $kind = ChartKind.Bar && $look$horizontal ~ if {
                (pen, w, h, top) ~ $paintHBar
            } { (pen, w, h, top) ~ $paintCategorical }
        }
    }

    let paintCategorical: { pen, w, h, top0, self |
        let ss: $allSeries
        let cats: $categoryNames
        let n: cats$size
        let range: ($isLine ~ not, n) ~ $valueRange
        let ticks: (range#0, range#1, 5) ~ Plot.niceTicks
        let top: top0 + 8.0
        let left: 24 + ($look$yLabel ~ $labelSpace) + ((pen, ticks) ~ $yTickWidth) + 10.0
        let right: w - 24.0
        let band: (right - left) / ((n, 1) ~ Plot.M.max)
        let xs: cats$mapIndexed { k, c | left + band * (k + 0.5) } ~ collect
        let catH: (pen, cats, xs, band, 0.0, false) ~ $categoryLabels
        let bottom: h - 24 - catH - ($look$xLabel ~ $labelSpace) + 0.0
        let yOf: { v | (bottom, top, v) ~ ticks$scale }

        (pen, ticks, left, right, yOf) ~ $paintValueAxis
        (pen, $look$yLabel, (top + bottom) / 2) ~ $paintYName
        (pen, cats, xs, band, bottom, true) ~ $categoryLabels
        (pen, $look$xLabel, (left + right) / 2, h) ~ $paintXName

        let base: ((ticks$lo, (0.0, ticks$hi) ~ Plot.M.min) ~ Plot.M.max) ~ yOf
        $kind ~ match {
            Bar => (pen, xs, band, yOf, base) ~ $paintBars
            Line => (pen, xs, yOf, false, base) ~ $paintLines
            _ => (pen, xs, yOf, true, base) ~ $paintLines
        }
    }

    // 値を書き添える（labels を設定したとき）
    let valueText: { pen, v, cx, y, self |
        let fm: (11.5, false) ~ pen$font
        pen$theme$text ~ pen$color
        (v ~ { x | (x, 2) ~ Plot.fmtAuto }, cx, y, fm) ~ pen$centered
    }

    let paintBars: { pen, xs, band, yOf, base, self |
        let ss: $allSeries
        let k: (ss$size, 1) ~ Plot.M.max
        let gap: 2.0
        let showLabels: $look$labels
        $look$stacked ~ if {
            let bw: (band * 0.6, 48.0) ~ Plot.M.min
            xs$size ~ repeat { idx |
                let cx: xs#idx
                var pos: 0.0
                var neg: 0.0
                // 0 でない値を持つ最後の系列（その棒だけ端を丸める）
                let last: ({ s | ((idx, (ss#s)$values) ~ Plot.at ? 0.0) != 0.0 } ~ ((0..<ss$size)$reverse)$find) ? -1
                ss$size ~ repeat { s |
                    let m: (idx, (ss#s)$values) ~ Plot.at
                    (m ~ Plot.has) ~ if {
                        let v: m ? 0.0
                        let from: (v >= 0) ~ if { pos } { neg }
                        let to: from + v
                        (v >= 0) ~ if { pos: to } { neg: to }
                        // 積み上げの間に 2px のすき間
                        let y0: (from ~ yOf) + ((from = 0.0) ~ if { 0.0 } { (v >= 0) ~ if { -gap / 2 } { gap / 2 } })
                        (s ~ pen$theme$color) ~ pen$color
                        ((cx - bw / 2, bw, to ~ yOf, y0, s = last) ~ Plot.bar) ~ pen$fill
                    }
                }
                showLabels ~ if {
                    let total: (ss$map { ser | (idx, ser$values) ~ Plot.at ? 0.0 })$sum
                    (pen, total, cx, (pos ~ yOf) - 5) ~ $valueText
                }
            }
        } {
            let groupW: (band * 0.72, k * 36.0) ~ Plot.M.min
            let bw: (groupW - gap * (k - 1)) / k
            xs$size ~ repeat { idx |
                let cx: xs#idx
                ss$size ~ repeat { s |
                    let m: (idx, (ss#s)$values) ~ Plot.at
                    (m ~ Plot.has) ~ if {
                        let v: m ? 0.0
                        let x: cx - groupW / 2 + s * (bw + gap)
                        (s ~ pen$theme$color) ~ pen$color
                        ((x, bw, v ~ yOf, base, true) ~ Plot.bar) ~ pen$fill
                        showLabels ~ if {
                            let fm: (11.5, false) ~ pen$font
                            let ty: (v >= 0) ~ if { (v ~ yOf) - 5 } { (v ~ yOf) + fm$getAscent + 3 }
                            (pen, v, x + bw / 2, ty) ~ $valueText
                        }
                    }
                }
            }
        }
    }

    let paintLines: { pen, xs, yOf, area, base, self |
        let ss: $allSeries
        let markers: xs$size <= 30
        let stackedNow: area && $look$stacked
        let stackBase: (0..<xs$size)$map { k | 0.0 } ~ Builder
        ss$size ~ repeat { s |
            let ser: ss#s
            let col: s ~ pen$theme$color
            // 値のない所で線を切る
            let segs: unit ~ Builder
            let seg: unit ~ Builder
            xs$size ~ repeat { idx |
                let m: (idx, ser$values) ~ Plot.at
                (m ~ Plot.has) ~ if {
                    let from: stackedNow ~ if { stackBase#idx } { 0.0 }
                    let v: (m ? 0.0) + from
                    stackedNow ~ if { (idx, v) ~ stackBase$set }
                    ((xs#idx, v ~ yOf, stackedNow ~ if { from ~ yOf } { base }) ~ Pt) ~ seg$add
                } {
                    seg$size > 0 ~ if { seg$build ~ segs$add; seg$clear }
                }
            }
            seg$size > 0 ~ if { seg$build ~ segs$add }
            segs ~ for { sg |
                area ~ if {
                    let up: sg$map { p | (p$x, p$y) ~ seq }
                    let down: sg$reverse$map { p | (p$x, p$low) ~ seq }
                    let poly: (down ~ up$concat) ~ Plot.path
                    poly$closePath
                    ((col, stackedNow ~ if { 200 } { 56 }) ~ Plot.alpha) ~ pen$color
                    poly ~ pen$fill
                }
                col ~ pen$color
                ((2, 1, 1) ~ BasicStroke) ~ pen$g$setStroke
                ((sg$map { p | (p$x, p$y) ~ seq }) ~ Plot.path) ~ pen$draw
                markers || sg$size = 1 ~ if { sg ~ for { p | (p$x, p$y, 8.0, col) ~ pen$dot } }
            }
            $look$labels ~ if {
                xs$size ~ repeat { idx |
                    let m: (idx, ser$values) ~ Plot.at
                    (m ~ Plot.has) ~ if {
                        let y: stackedNow ~ if { stackBase#idx } { m ? 0.0 }
                        (pen, m ? 0.0, xs#idx, (y ~ yOf) - 9) ~ $valueText
                    }
                }
            }
        }
        1 ~ pen$stroke
    }

    // ---------- 横向きの棒 ----------

    let paintHBar: { pen, w, h, top0, self |
        let ss: $allSeries
        let cats: $categoryNames
        let n: cats$size
        let range: (true, n) ~ $valueRange
        let ticks: (range#0, range#1, 5) ~ Plot.niceTicks
        let fm: (12, false) ~ pen$font
        let catW: ((cats$map { c | c ~ fm$stringWidth })$max ? 0, 180) ~ Plot.M.min
        let left: 24 + catW + 12.0
        let right: w - 24 - 16.0
        let top: top0 + 4.0
        let bottom: h - 24 - fm$getHeight - 8 - ($look$yLabel ~ $labelSpace) + 0.0
        let band: (bottom - top) / ((n, 1) ~ Plot.M.max)
        let xOf: { v | (left, right, v) ~ ticks$scale }
        // 縦の補助線と目盛り
        ticks$values ~ for { v |
            let x: v ~ xOf
            ((v = 0.0) ~ if { pen$theme$axis } { pen$theme$grid }) ~ pen$color
            (x, top, x, bottom) ~ pen$line
            pen$theme$textSub ~ pen$color
            (v ~ ticks$label, x, bottom + fm$getAscent + 6, fm) ~ pen$centered
        }
        // 横向きでは、値の軸（下）に y の名前を書く
        (pen, $look$yLabel, (left + right) / 2, h) ~ $paintXName
        let k: (ss$size, 1) ~ Plot.M.max
        let groupH: (band * 0.72, k * 28.0) ~ Plot.M.min
        let gap: 2.0
        let bh: (groupH - gap * (k - 1)) / k
        let base: ((ticks$lo, (0.0, ticks$hi) ~ Plot.M.min) ~ Plot.M.max) ~ xOf
        n ~ repeat { idx |
            let cy: top + band * (idx + 0.5)
            let fm2: (12, false) ~ pen$font
            pen$theme$textSub ~ pen$color
            ((cats#idx, fm2, catW) ~ Plot.ellipsize, left - 10, cy + fm2$getAscent / 2.0 - 1, fm2) ~ pen$rightAligned
            ss$size ~ repeat { s |
                let m: (idx, (ss#s)$values) ~ Plot.at
                (m ~ Plot.has) ~ if {
                    let v: m ? 0.0
                    let y: cy - groupH / 2 + s * (bh + gap)
                    let x1: v ~ xOf
                    let r: (4.0, (bh / 2, (x1 - base) ~ Plot.M.abs) ~ Plot.M.min) ~ Plot.M.min
                    let p: 1 ~ Path2D.Double
                    let sgn: (x1 >= base) ~ if { 1.0 } { -1.0 }
                    (base, y) ~ p$moveTo
                    (x1 - sgn * r, y) ~ p$lineTo
                    (x1, y, x1, y + r) ~ p$quadTo
                    (x1, y + bh - r) ~ p$lineTo
                    (x1, y + bh, x1 - sgn * r, y + bh) ~ p$quadTo
                    (base, y + bh) ~ p$lineTo
                    p$closePath
                    (s ~ pen$theme$color) ~ pen$color
                    p ~ pen$fill
                    $look$labels ~ if {
                        let fm3: (11.5, false) ~ pen$font
                        let t: (v, 2) ~ Plot.fmtAuto
                        pen$theme$text ~ pen$color
                        let tx: (v >= 0) ~ if { x1 + 5 } { x1 - 5 - (t ~ fm3$stringWidth) }
                        (t, tx, y + bh / 2 + fm3$getAscent / 2.0 - 1) ~ pen$text
                    }
                }
            }
        }
    }

    // ---------- 散布図 ----------

    let paintScatter: { pen, w, h, top0, self |
        let ps: $data$points
        let allX: ps$flatMap { p | p$xs } ~ collect
        let allY: ps$flatMap { p | p$ys } ~ collect
        let tx: (allX$min ? 0.0, allX$max ? 1.0, 5) ~ Plot.niceTicks
        let ty: ($look$yMin ? (allY$min ? 0.0), $look$yMax ? (allY$max ? 1.0), 5) ~ Plot.niceTicks
        let fm: (12, false) ~ pen$font
        let top: top0 + 8.0
        let left: 24 + ($look$yLabel ~ $labelSpace) + ((pen, ty) ~ $yTickWidth) + 10.0
        let right: w - 24 - 8.0
        let bottom: h - 24 - fm$getHeight - 8 - ($look$xLabel ~ $labelSpace) + 0.0
        let xOf: { v | (left, right, v) ~ tx$scale }
        let yOf: { v | (bottom, top, v) ~ ty$scale }
        (pen, ty, left, right, yOf) ~ $paintValueAxis
        let fm2: (12, false) ~ pen$font
        tx$values ~ for { v |
            let x: v ~ xOf
            pen$theme$grid ~ pen$color
            (x, top, x, bottom) ~ pen$line
            pen$theme$textSub ~ pen$color
            (v ~ tx$label, x, bottom + fm2$getAscent + 6, fm2) ~ pen$centered
        }
        (pen, $look$yLabel, (top + bottom) / 2) ~ $paintYName
        (pen, $look$xLabel, (left + right) / 2, h) ~ $paintXName
        let size: ((ps$map { p | p$xs$size })$sum > 400) ~ if { 6.0 } { 8.0 }
        ps$size ~ repeat { s |
            let p: ps#s
            let col: s ~ pen$theme$color
            p$xs$size ~ repeat { k | ((p$xs#k) ~ xOf, (p$ys#k) ~ yOf, size, col) ~ pen$dot }
        }
        $data$lines ~ for { l | (pen, l, tx, ty, xOf, yOf) ~ self$paintRefLine }
    }

    // 直線の、軸の範囲に入る部分を描く
    let paintRefLine: { pen, l@RefLine, tx, ty, xOf, yOf, self |
        let yAt: { x | l$intercept + l$slope * x }
        var x1@Double: tx$lo
        var x2@Double: tx$hi
        (l$slope != 0.0) ~ if {
            let a: (ty$lo - l$intercept) / l$slope
            let b: (ty$hi - l$intercept) / l$slope
            x1: (x1, (a, b) ~ Plot.M.min) ~ Plot.M.max
            x2: (x2, (a, b) ~ Plot.M.max) ~ Plot.M.min
        }
        let y: x1 ~ yAt
        (x1 < x2) && (y >= ty$lo - 0.000001 * ty$step) && (y <= ty$hi + 0.000001 * ty$step) ~ if {
            (1 ~ pen$theme$color) ~ pen$color
            2 ~ pen$stroke
            (x1 ~ xOf, y ~ yOf, x2 ~ xOf, (x2 ~ yAt) ~ yOf) ~ pen$line
            1 ~ pen$stroke
        }
    }

    // ---------- ヒストグラム ----------

    let paintHistogram: { pen, w, h, top0, self |
        let vs: $data$values
        let lo0: vs$min ? 0.0
        let hi0: vs$max ? 1.0
        let k: $look$bins ? ((1, (50, vs$size ~ Plot.M.sqrt ~ Plot.M.ceil ~ toInt) ~ Plot.M.min) ~ Plot.M.max)
        let edges: (lo0, hi0, k) ~ Plot.niceTicks
        let lo: edges$lo
        let hi: (edges$hi, lo + edges$step) ~ Plot.M.max
        let bins: (1, ((hi - lo) / edges$step) ~ round) ~ Plot.M.max
        let binOf: { v | (bins - 1, (0, ((v - lo) / edges$step) ~ toInt) ~ Plot.M.max) ~ Plot.M.min }
        // 区間ごとの件数（値の番号で数えて足していく）
        let counts: (0..<bins)$map { b | 0 } ~ Builder
        vs ~ for { v |
            let b: v ~ binOf
            (b, (counts#b) + 1) ~ counts$set
        }
        let ty: (0, (counts$build$max ? 1, 1) ~ Plot.M.max, 5) ~ Plot.niceTicks
        let fm: (12, false) ~ pen$font
        let top: top0 + 8.0
        let left: 24 + 22 + ((pen, ty) ~ $yTickWidth) + 10.0
        let right: w - 24 - 8.0
        let bottom: h - 24 - fm$getHeight - 8 - ($look$xLabel ~ $labelSpace) + 0.0
        let xOf: { v | left + (v - lo) / (hi - lo) * (right - left) }
        let yOf: { v | (bottom, top, v) ~ ty$scale }
        (pen, ty, left, right, yOf) ~ $paintValueAxis
        ($look$yLabel ? "件数", 32, (top + bottom) / 2) ~ pen$yAxisLabel
        (pen, $look$xLabel, (left + right) / 2, h) ~ $paintXName
        // 区間の境目の目盛り（多ければ間引く）
        let every: (1, (bins / 10.0) ~ Plot.M.ceil ~ toInt) ~ Plot.M.max
        let fm2: (12, false) ~ pen$font
        pen$theme$textSub ~ pen$color
        bins + 1 ~ repeat { b |
            ((b % every) = 0) ~ if {
                let v: lo + b * edges$step
                (v ~ edges$label, v ~ xOf, bottom + fm2$getAscent + 6, fm2) ~ pen$centered
            }
        }
        (0 ~ pen$theme$color) ~ pen$color
        bins ~ repeat { b |
            ((counts#b) > 0) ~ if {
                let x0: ((lo + b * edges$step) ~ xOf) + 1
                let x1: ((lo + (b + 1) * edges$step) ~ xOf) - 1   // 隣の棒との間に 2px のすき間
                ((x0, x1 - x0, (counts#b) ~ yOf, 0.0 ~ yOf, true) ~ Plot.bar) ~ pen$fill
            }
        }
        $look$labels ~ if {
            bins ~ repeat { b |
                ((counts#b) > 0) ~ if { (pen, counts#b, (lo + (b + 0.5) * edges$step) ~ xOf, ((counts#b) ~ yOf) - 5) ~ $valueText }
            }
            (0 ~ pen$theme$color) ~ pen$color
        }
    }

    // ---------- ドーナツ ----------

    let paintPie: { pen, w, h, top, self |
        ($allSeries$size > 0) ~ if {
            let ser: $allSeries#0
            let cats: $categoryNames
            let n: cats$size
            let vals: (0..<n)$map { k | (0.0, (k, ser$values) ~ Plot.at ? 0.0) ~ Plot.M.max } ~ collect
            let total: vals$sum ~ toDouble
            // 凡例は右側に縦に並べる（名前と割合）
            let fm: (12.5, false) ~ pen$font
            let pct: vals$map { v | (total > 0) ~ if { ((v / total * 100, 1) ~ Plot.fmtAuto) + "%" } { "-" } } ~ collect
            let legendW: (260, (((0..<n)$map { k | ((cats#k) ~ fm$stringWidth) + ((pct#k) ~ fm$stringWidth) })$max ? 0) + 44) ~ Plot.M.min
            let areaW: w - 48 - legendW - 24
            let areaH: h - top - 24
            let dm: (((areaW, areaH) ~ Plot.M.min) ~ toDouble, 40.0) ~ Plot.M.max
            let cx: 24 + areaW / 2.0
            let cy: top + areaH / 2.0
            var start: 90.0
            n ~ repeat { k |
                let v: vals#k
                total > 0 && v > 0 ~ if {
                    let ext: v / total * 360
                    (k ~ pen$theme$color) ~ pen$color
                    ((cx - dm / 2, cy - dm / 2, dm, dm, start, -ext, Arc2D.PIE) ~ Arc2D.Double) ~ pen$fill
                    start: start - ext
                }
            }
            // 扇の間の 2px のすき間
            pen$theme$surface ~ pen$color
            2 ~ pen$stroke
            start: 90.0
            (({ v | v > 0 } ~ vals$count) > 1) ~ if {
                vals ~ for { v |
                    total > 0 && v > 0 ~ if {
                        let a: start ~ Plot.M.toRadians
                        (cx, cy, cx + (a ~ Plot.M.cos) * dm / 2, cy - (a ~ Plot.M.sin) * dm / 2) ~ pen$line
                        start: start - v / total * 360
                    }
                }
            }
            1 ~ pen$stroke
            // 中央の穴と合計
            let hole: dm * 0.58
            (cx - hole / 2, cy - hole / 2, hole, hole) ~ pen$ellipse
            let big: ((14.0, ((dm / 9), 30.0) ~ Plot.M.min) ~ Plot.M.max)
            let fmBig: (big, true) ~ pen$font
            pen$theme$text ~ pen$color
            ((total, 2) ~ Plot.fmtAuto, cx, cy + fmBig$getAscent / 2.0 - 2, fmBig) ~ pen$centered
            (ser$name != "") ~ if {
                let fmS: (12, false) ~ pen$font
                pen$theme$textSub ~ pen$color
                (ser$name, cx, cy + big / 2 + fmS$getAscent + 4, fmS) ~ pen$centered
            }
            // 凡例
            let fmL: (12.5, false) ~ pen$font
            let rowH: fmL$getHeight + 6
            let lx: w - 24 - legendW
            var ly: cy - n * rowH / 2.0
            n ~ repeat { k |
                (k ~ pen$theme$color) ~ pen$color
                (lx, ly + (rowH - 12) / 2.0, 12, 12, 4) ~ pen$roundRect
                pen$theme$text ~ pen$color
                ((cats#k, fmL, legendW - 44 - ((pct#k) ~ fmL$stringWidth)) ~ Plot.ellipsize, lx + 18, ly + (rowH + fmL$getAscent) / 2.0 - 2) ~ pen$text
                pen$theme$textSub ~ pen$color
                (pct#k, lx + legendW, ly + (rowH + fmL$getAscent) / 2.0 - 2, fmL) ~ pen$rightAligned
                ly: ly + rowH
            }
        }
    }
}

// ============================================================
// 表
// ============================================================

// 数は右寄せ（桁区切り付き、小数点以下は列ごとにそろえる）、それ以外は左寄せ。
// 行が多ければ途中を省いて「… n 行 …」と書く。heat(列名) で、その列の数の大きさを背景の濃さで表す。

// 表の設定（decimals の Null は列ごとに値に合わせる）
let TableLook: [maxRows@Int, decimals@Int?, heat@Seq<String>, footer@Bool]
let defaultTable: (30, Maybe.Null, seq, true) ~ TableLook

let TableImage: [titles@Seq<String>, rows@Seq<Seq>, impl<IImage> style@Style, look@TableLook] {

    @IImage {
        impl let withStyle: { st, self | self ~ [style: st] }

        impl let measure: { pen, self |
            let lineW: { line, size, bold | line ~ match { Value[t] => (t ~ ((size, bold) ~ pen$font)$stringWidth) + 40; _ => 0 } }
            let w: ((pen ~ $widths)$sum) + 40
            let tw: ($style$title, 18, true) ~ lineW
            let sw: ($style$subtitle, 13, false) ~ lineW
            let rh: pen ~ $rowH
            let footH: $look$footer ~ if { ((12, false) ~ pen$font)$getHeight + 10 } { 0 }
            let hh: 20 + (pen ~ $titleHeight) + rh * ($shownRows$size + 1) + footH + 20
            ($style$width ? #(w, tw, sw, 200)$max ? 200, $style$height ? hh) ~ seq
        }

        impl let paint: { pen, w, h, self |
            let top: (pen, 20, 16, w - 40) ~ $paintTitle
            let ws0: pen ~ $widths
            // 幅を指定されたら、列の幅を比例して合わせる
            let avail: w - 40
            let ws: (ws0$sum > avail) ~ if { ws0$map { cw | cw * avail / ws0$sum } ~ collect } { ws0 }
            let tableW: ws$sum
            let rh: pen ~ $rowH
            // 列の左端（acc を変えながら計算するので、ここで1度だけ計算する）
            var acc@Double: 20
            let xs: ws$map { cw | acc: acc + cw; acc - cw } ~ collect
            let cellPad: 12
            let mid: { y, fm | y + (rh + fm$getAscent - fm$getDescent) / 2.0 }

            // 色付けする列の範囲 [lo, hi]
            let heatRange: (0..<$titles$size)$map { c |
                (($titles#c) ~ $look$heat$contains) ~ if {
                    let vs: $rows$flatMap { r | (c, r) ~ $cell ~ $numberIn }
                    ((vs$min ? 0.0) ~ toDouble, (vs$max ? 0.0) ~ toDouble) ~ seq ~ Maybe.Value
                } { Maybe.Null }
            } ~ collect

            // 見出し
            var y: top + 0.0
            pen$theme$headerBg ~ pen$color
            (20, y, tableW, rh) ~ pen$rect
            let fmH: (13, true) ~ pen$font
            $titles$size ~ repeat { c |
                let s: ($titles#c, fmH, (ws#c) - 2 * cellPad) ~ Plot.ellipsize
                pen$theme$text ~ pen$color
                (c ~ $numericColumn) ~ if {
                    (s, (xs#c) + (ws#c) - cellPad, (y, fmH) ~ mid, fmH) ~ pen$rightAligned
                } { (s, (xs#c) + cellPad, (y, fmH) ~ mid) ~ pen$text }
            }
            y: y + rh
            pen$theme$axis ~ pen$color
            1 ~ pen$stroke
            (20, y, 20 + tableW, y) ~ pen$line

            // 行
            let fm: (13, false) ~ pen$font
            let shown: $shownRows
            shown$size ~ repeat { k |
                let row: shown#k
                (row ~ Plot.has) ~ if {
                    let r: row ? seq
                        ((k % 2) = 1) ~ if {
                            pen$theme$stripe ~ pen$color
                            (20, y, tableW, rh) ~ pen$rect
                        }
                        $titles$size ~ repeat { c |
                            let v: (c, r) ~ $cell
                            var ink: pen$theme$text
                            let hr: heatRange#c
                            (hr ~ Plot.has) && (v ~ Plot.isNum) ~ if {
                                let lohi: hr ? seq
                                let dv: (v ~ $numberIn)#0
                                let t: (((lohi#1) > (lohi#0)) ~ if { (dv - (lohi#0)) / ((lohi#1) - (lohi#0)) } { 1.0 })
                                let bg: (pen$theme$seqLow, pen$theme$seqHigh, t) ~ Plot.mix
                                bg ~ pen$color
                                ((xs#c) + 1, y + 1, (ws#c) - 2.0, rh - 2.0) ~ pen$rect
                                ((bg ~ Plot.luminance) < 0.45) ~ if { ink: Color.WHITE }
                            }
                            let s: ((c, v) ~ $text, fm, (ws#c) - 2 * cellPad) ~ Plot.ellipsize
                            ink ~ pen$color
                            (v ~ Plot.isNum) ~ if {
                                (s, (xs#c) + (ws#c) - cellPad, (y, fm) ~ mid, fm) ~ pen$rightAligned
                            } { (s, (xs#c) + cellPad, (y, fm) ~ mid) ~ pen$text }
                        }
                } {
                        pen$theme$textSub ~ pen$color
                        let s: "… " + ($rows$size - (shown$size - 1)) + " 行 …"
                        (s, 20 + tableW / 2.0, (y, fm) ~ mid, fm) ~ pen$centered
                }
                y: y + rh
            }
            pen$theme$grid ~ pen$color
            (20, y, 20 + tableW, y) ~ pen$line

            $look$footer ~ if {
                let fmF: (12, false) ~ pen$font
                pen$theme$textSub ~ pen$color
                ("(" + $rows$size + " 行 × " + $titles$size + " 列)", 20, y + 8 + fmF$getAscent) ~ pen$text
            }
        }
    }

    // ---------- 設定 ----------

    // 表示する行の数の上限（越えたら最初と最後を残して省く。既定 30）
    let maxRows: { n, self | self ~ [look$maxRows: (2, n ~ toInt) ~ Plot.M.max] }
    // 数の小数点以下の桁数（既定は列ごとに値に合わせて最大 2 桁）
    let decimals: { n, self | self ~ [look$decimals: (0, (10, n ~ toInt) ~ Plot.M.min) ~ Plot.M.max] }
    // 列の数の大きさを背景の濃さで表す（列名 1つか列名の Seq）
    let heat: { cols, self | self ~ [look$heat: (cols ~ Seq.caseSingle)$map { c | c ~ str } ~ collect] }
    // 下の「(n 行 × m 列)」を書くか
    let footer: { on, self | self ~ [look$footer: on] }

    // ---------- 中身 ----------

    let cell: { c, r, self | (c < r$size) ~ if { r#c } { "" } }
    // 数のセルなら [Double]、そうでなければ []
    let numberIn: { v, self | (v ~ Plot.isNum) ~ if { v ~ toDouble ~ seq } { seq } }

    // 表示する行（Maybe.Null は省略の行）
    let shownRows: { self |
        let limit: $look$maxRows
        let wrap: $rows$map { r | r ~ Maybe.Value } ~ collect
        ($rows$size <= limit) ~ if { wrap } {
            let head: (limit + 1) / 2
            ((limit - head) ~ wrap$takeLast) ~ (Maybe.Null ~ (head ~ wrap$take))$concat
        }
    }

    // 数の列か（数とからのセルだけで、数が 1つ以上）
    let numericColumn: { c, self |
        let cells: $rows$map { r | (c, r) ~ $cell }
        (Plot.isNum ~ cells$any) && ({ v | (v ~ Plot.isNum) || v = "" } ~ cells$all)
    }

    // 列ごとの小数点以下の桁数（列の中の小数で必要な最大の桁。最大 2）
    let colDecimals: { c, self |
        (($rows$map { r |
            let v: (c, r) ~ $cell
            ((v, Double) ~ is) ~ if { (v, 2) ~ Plot.autoDecimals } { 0 }
        })$max) ? 0
    }

    let text: { c, v, self |
        (v ~ Plot.isNum) ~ if { (v, $look$decimals ? (c ~ $colDecimals)) ~ Plot.fmt } { v ~ str }
    }

    let rowH: { pen, self | ((13, false) ~ pen$font)$getHeight + 14 }

    // 列の幅（見出しと表示する行の、いちばん広い文字 + 余白。最大 260）
    let widths: { pen, self |
        let shown: Plot.vals ~ $shownRows$flatMap ~ collect
        (0..<$titles$size)$map { c |
            let hw: ($titles#c) ~ ((13, true) ~ pen$font)$stringWidth
            let fm: (13, false) ~ pen$font
            let cw: ((shown$map { r | ((c, (c, r) ~ $cell) ~ $text) ~ fm$stringWidth })$max) ? 0
            (((hw, cw) ~ Plot.M.max, 260) ~ Plot.M.min) + 24
        } ~ collect
    }
}

// ============================================================
// 使う側の関数（設定は「値…, 対象」の順。~ でつなげられる）
// ============================================================

namespace Chart {

    // 空のグラフ（kind は bar、line、area、scatter、histogram、pie のどれか）
    let new: { kind |
        let k: kind ~ match {
            "bar" => ChartKind.Bar
            "line" => ChartKind.Line
            "area" => ChartKind.Area
            "scatter" => ChartKind.Scatter
            "histogram" => ChartKind.Histogram
            "pie" => ChartKind.Pie
            _ => { "グラフの種類は bar、line、area、scatter、histogram、pie のどれかです: " + kind } ~ panic
        }
        (k, defaultStyle, defaultLook, (seq, seq, seq, seq, seq) ~ ChartData) ~ ChartImage
    }

    // 表（列名と行）
    let table: { titles, rows | ((titles ~ collect)$map { t | t ~ str } ~ collect, (rows ~ collect)$map { r | r ~ collect } ~ collect, defaultStyle, defaultTable) ~ TableImage }

    // ---------- Seq から作る ----------

    // 項目と値の列から: (categories, values) ~ Chart.bar
    let fromSeries: { kind, categories, values | ("", values) ~ (categories ~ (kind ~ new)$categories)$series }
    let bar: { categories, values | ("bar", categories, values) ~ fromSeries }
    let line: { categories, values | ("line", categories, values) ~ fromSeries }
    let area: { categories, values | ("area", categories, values) ~ fromSeries }
    let pie: { categories, values | ("pie", categories, values) ~ fromSeries }

    // x の列と y の列から: (xs, ys) ~ Chart.scatter
    let scatter: { xs, ys | ("", xs, ys) ~ ("scatter" ~ new)$points }

    // 値の列と区間の数から（bins が 0 なら自動）: (values, 10) ~ Chart.histogram
    let histogram: { values, bins |
        let c: values ~ ("histogram" ~ new)$values
        (bins > 0) ~ if { bins ~ c$bins } { c }
    }

    // ---------- データを足す ----------

    let categories: { xs, c | xs ~ c$categories }
    let series: { name, values, c | (name, values) ~ c$series }        // 系列を足す（2つ以上で凡例が付く）
    let points: { name, xs, ys, c | (name, xs, ys) ~ c$points }        // 散布図の点の列を足す
    let refLine: { a, b, c | (a, b) ~ c$refLine }                      // 散布図に直線 y = a + b * x を重ねる

    // ---------- 見た目（グラフと表の両方）----------

    let title: { t, c | t ~ c$title }
    let subtitle: { t, c | t ~ c$subtitle }
    let size: { w, h, c | (w, h) ~ c$size }          // 論理ピクセル（既定 800×500。表は内容に合わせる）
    let theme: { name, c | name ~ c$theme }          // "light" か "dark"
    let scale: { r, c | r ~ c$scale }                // 画素の倍率（既定 2）
    let font: { family, c | family ~ c$font }

    // ---------- 見た目（グラフ）----------

    let xLabel: { t, c | t ~ c$xLabel }
    let yLabel: { t, c | t ~ c$yLabel }
    let yRange: { lo, hi, c | (lo, hi) ~ c$yRange }
    let stacked: { c | true ~ c$stacked }            // 棒・面を積み上げる
    let labels: { c | true ~ c$labels }              // 値を書き添える
    let horizontal: { c | true ~ c$horizontal }      // 横向きの棒
    let bins: { n, c | n ~ c$bins }

    // ---------- 見た目（表）----------

    let maxRows: { n, t | n ~ t$maxRows }            // 表示する行の上限（既定 30。越えたら途中を省く）
    let decimals: { n, t | n ~ t$decimals }          // 小数点以下の桁数
    let heat: { cols, t | cols ~ t$heat }            // 列の数の大きさを背景の濃さで表す
    let noFooter: { t | false ~ t$footer }

    // ---------- 書き出す ----------

    // ファイルに書き出し、書いたパスを返す（形式は拡張子で決める: png、jpg、gif、bmp）
    let save: { path, c | path ~ c$save }
    // 画像（java.awt.image.BufferedImage）と PNG のバイト列
    let image: { c | c$render }
    let png: { c | c$toPng }
}
