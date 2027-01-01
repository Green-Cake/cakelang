// Cake Studio: Cake で書いた、小さな統計アプリ
//
//   左上 … Cake のソースを書く。実行（F5 か Ctrl+Enter）すると、選んでいる部分か、全体を実行する
//   左下 … コンソール。outln の出力、式の値、エラーを表示する
//   右   … 画像。式の値がグラフか DataFrame なら、ここに描く。前後の画像には Ctrl+← と Ctrl+→ で移る
//
// ソースは CakeSession が、アプリとは別の環境で実行する。宣言は、アプリを閉じるまで残る。

// AWT を使い始める前に、画面を使うことを決める（chart.cake は、設定がなければ画面なしにする）
("java.awt.headless", "false") ~ java.lang.System.setProperty

use `swing`
use `panes`
use `icon`
use `file`
use java.awt.image.BufferedImage
use javax.swing.JTextPane
use org.crpth.cake.CakeSession
use org.crpth.cake.SessionOutput

// ソースを実行する環境に、はじめから用意しておくもの。
// 最後の view は表示の仕方で、グラフと表を画像に変える（ほかの値はそのまま）
let environment: "
use `dataframe`
use `chart`
let view<IImage>: { c | c$render }
let view<DataFrame>: { d | d$tableImage$render }
let view<Regression>: { m | m$summary }
let view<_>: { v | v }
view
"

let sample: "// F5 か Ctrl+Enter で実行（選んでいる部分があれば、そこだけ）
let df: #(
    \"month,city,sales,visitors\",
    \"1,Tokyo,120,340\", \"1,Osaka,80,210\",
    \"2,Tokyo,150,400\", \"2,Osaka,95,260\",
    \"3,Tokyo,170,430\", \"3,Osaka,130,330\"
) ~ IO.readCsv

// 出力はコンソールに出る
(\"平均の売上: \" + ((\"sales\" ~ df$mean) ? 0.0)) ~ outln
(\"city\", \"sales\", Seq.sum) ~ df$groupBy

// 式の値がグラフなら、右に描く
let total: (\"city\", \"sales\", Seq.sum) ~ df$groupBy
(\"city\", \"sales\") ~ total$barChart ~ (\"都市別の売上\" ~ Chart.title) ~ Chart.labels

// 回帰: 結果の表はコンソールに、グラフは右に出る
let model: (\"visitors\", \"sales\") ~ df$regress
model
model$chart ~ (\"来客数と売上\" ~ Chart.title)
"

// ---------- 状態 ----------

var path@String?: Maybe.Null                 // 開いているファイル
var saved: sample                            // 最後に開いたか、保存した内容
var crlf: false                              // 改行が CRLF のファイルか

// ---------- 画面と実行 ----------

unit ~ Swing.nativeLook
let console: (unit ~ JTextPane) ~ Console
14 ~ Swing.mono ~ console$area$setFont
false ~ console$area$setEditable
let gallery: (theme ~ Swing.carousel, { img | img ~ saveImage }) ~ Gallery

// 実行の結果を画面に渡す。セッションのスレッドから呼ばれるので、画面のスレッドに移す
let Screen: [console@Console, gallery@Gallery] {
    @SessionOutput {
        impl let text: { s, self | (s ~ Entry.Text) ~ self$post }
        impl let value: { v, self |
            (v, BufferedImage) ~ is ~ if { { v ~ self$gallery$add } ~ Swing.later } { (v ~ Entry.Value) ~ self$post }
        }
        impl let error: { m, self | (m ~ Entry.Error) ~ self$post }
        impl let done: { ok, self | { false ~ setRunning } ~ Swing.later }
    }
    let post: { entry@Entry, self | { entry ~ self$console$print } ~ Swing.later }
}
let session: ((console, gallery) ~ Screen) ~ CakeSession

let runButton: ("▶ 実行", { e | unit ~ runSource }) ~ button
let editor: (16 ~ Swing.textArea, (
    ("開く", { e | unit ~ openFile }) ~ button,
    ("保存", { e | unit ~ saveFile }) ~ button,
    runButton
) ~ seq) ~ Editor
let layout: ((((editor$view, console$view, 0.65) ~ Swing.rows) ~ theme$split, gallery$view, 0.5) ~ Swing.columns) ~ theme$split
let window: ("Cake Studio", layout, 1280, 800, theme, { unit ~ canDiscard }) ~ Swing.appWindow
(theme ~ CakeIcon.images, window) ~ Swing.setIcons
let dialogs: (theme, window) ~ Swing.dialogs

let fileName@String? -> String: match { Value[p] => (p ~ java.io.File<String>)$getName; Null => "無題.cake" }

let setRunning: { on@Bool |
    (on ~ not) ~ runButton$setEnabled
    (on ~ if { "実行中…" } { "▶ 実行" }) ~ runButton$setText
    unit
}

let runSource: { u |
    runButton$isEnabled ~ if {
        true ~ setRunning
        ((path ~ fileName) ~ Entry.Input) ~ console$print
        (editor$target, path ~ fileName) ~ session$start
    }
    unit
}

// ---------- ファイル ----------

// 保存していない変更があれば、捨ててよいか尋ねる
let canDiscard: { u |
    editor$text = saved || (("保存していない変更があります。破棄しますか？", "破棄") ~ dialogs$confirm)
}

let useFile: { p@String, text@String |
    path: p ~ Maybe.Value
    saved: text
    (p ~ java.io.File<String>)$getAbsoluteFile$getParent ~ session$setBaseDir
    ((path ~ fileName) + " - Cake Studio") ~ window$setTitle
    unit
}

let openFile: { u |
    (unit ~ canDiscard) ~ if {
        ("Cake のソース", "cake") ~ dialogs$chooseOpen ~ match {
            Value[p] => {
                let raw: (p ~ Path)$read$get
                crlf: "\r\n" ~ raw$contains
                let text: ("\r\n", "\n") ~ raw$replaceAll
                text ~ editor$load
                (p, text) ~ useFile
            }
            Null => unit
        }
    }
    unit
}

let saveFile: { u |
    let target: path ~ match { Value[p] => p ~ Maybe.Value; Null => ("Cake のソース", "cake") ~ dialogs$chooseSave }
    target ~ match {
        Value[p] => {
            let text: editor$text
            ((crlf ~ if { ("\n", "\r\n") ~ text$replaceAll } { text }) ~ (p ~ Path)$write)$get
            (p, text) ~ useFile
        }
        Null => unit
    }
    unit
}

let saveImage: { img@BufferedImage |
    ("PNG 画像", "png") ~ dialogs$chooseSave ~ match {
        Value[p] => {
            (((img, "png", p ~ java.io.File<String>) ~ javax.imageio.ImageIO.write) ? false) ~ if { unit } {
                "画像を書き出せませんでした: " + p ~ dialogs$alert
            }
        }
        Null => unit
    }
    unit
}

// ---------- 起動 ----------

let start: {
    sample ~ editor$load
    ("F5", { e | unit ~ runSource }, layout) ~ Swing.bindKey
    ("ctrl ENTER", { e | unit ~ runSource }, layout) ~ Swing.bindKey
    ("ctrl S", { e | unit ~ saveFile }, layout) ~ Swing.bindKey
    ("ctrl O", { e | unit ~ openFile }, layout) ~ Swing.bindKey
    // 文字の欄にいるときも画像を動かす（欄がもともと持つ、単語ごとの移動は使わない）
    (editor$area, console$area) ~ seq ~ for { a@javax.swing.JComponent |
        ("ctrl LEFT", a) ~ Swing.releaseKey
        ("ctrl RIGHT", a) ~ Swing.releaseKey
    }
    ("ctrl LEFT", { e | -1 ~ gallery$move }, layout) ~ Swing.bindKey
    ("ctrl RIGHT", { e | 1 ~ gallery$move }, layout) ~ Swing.bindKey
    true ~ window$setVisible
    editor$area$requestFocusInWindow
    unit
}

environment ~ session$prepare
start ~ Swing.later
