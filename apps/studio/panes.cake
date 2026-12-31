// 画面の 3 つの部分: ソース、コンソール、画像
use `swing`
use java.awt.Color
use java.awt.Component
use java.awt.image.BufferedImage
use javax.swing.JTextArea
use javax.swing.JTextPane
use javax.swing.text.SimpleAttributeSet
use javax.swing.text.StyleConstants

// 画面とコンソールの配色
let theme: Swing.dark
let inputColor: (110, 180, 255) ~ Color
let textColor: (220, 226, 238) ~ Color
let valueColor: (126, 211, 160) ~ Color
let errorColor: (255, 128, 128) ~ Color

// 画面の部分に共通のもの
let Pane: trait {
    let caption@Self -> String
    let tools@Self -> Seq<Component>                    // 帯に並べるボタン
    let body@Self -> Component

    // 上に名前とボタン、下に中身
    let view: { self |
        let head: ((" " + self$caption + "  ") ~ javax.swing.JLabel) ~ theme$label
        (((head ~ self$tools$prepend) ~ Swing.bar) ~ theme$toolbar, self$body) ~ Swing.framed
    }
}

let button: { text, f | ((text, f) ~ Swing.button) ~ theme$button }

// ---------- ソース ----------

let Editor: [area@JTextArea, actions@Seq<Component>] {
    @Pane {
        impl let caption: { self | "ソース" }
        impl let tools: { self | $actions }
        impl let body: { self | (($area ~ theme$text) ~ Swing.scroll) ~ theme$scroll }
    }
    let text: { self | $area$getText }
    // 選んでいる部分。なければ全体
    let target: { self |
        ($area$getSelectionStart = $area$getSelectionEnd) ~ if { $area$getText } { $area$getSelectedText }
    }
    let load: { s, self |
        s ~ $area$setText
        0 ~ $area$setCaretPosition
        unit
    }
}

// ---------- コンソール ----------

let Entry: enum {
    Input[name@String]
    Text[s@String]
    Value[v@_]
    Error[message@String]
}

let Console: [area@JTextPane] {
    @Pane {
        impl let caption: { self | "コンソール" }
        impl let tools: { self | (("消去", { e | self$clear }) ~ button) ~ seq }
        impl let body: { self | (($area ~ theme$text) ~ Swing.scroll) ~ theme$scroll }
    }
    let clear: { self | "" ~ $area$setText; unit }

    let print: { entry@Entry, self |
        entry ~ match {
            Input[name] => ("> " + name + "\n", inputColor) ~ self$write
            Text[s] => (s, textColor) ~ self$write
            Value[v] => ((v ~ str) + "\n", valueColor) ~ self$write
            Error[m] => ("エラー: " + m + "\n", errorColor) ~ self$write
        }
    }
    let write: { s@String, color@Color, self |
        let style: unit ~ SimpleAttributeSet
        (style, color) ~ StyleConstants.setForeground
        let doc: $area$getDocument
        ((doc$getLength, s, style) ~ doc$insertString)$get
        doc$getLength ~ $area$setCaretPosition
        unit
    }
}

// ---------- 画像 ----------

// これまでの画像を覚えておき、◀ ▶ か、左右に小さく見える画像で行き来する
let Gallery: [slides@Swing.Carousel, save@Function] {
    @Pane {
        impl let caption: { self | "画像" }
        impl let tools: { self |
            (("◀", { e | -1 ~ self$move }) ~ button,
             ("▶", { e | 1 ~ self$move }) ~ button,
             ("画像を保存", { e | (self$slides$count = 0) ~ if { unit } { self$slides$current ~ self$save } }) ~ button) ~ seq
        }
        impl let body: { self | $slides }
    }
    let add: { img@BufferedImage, self | img ~ $slides$push }
    let move: { d@Int, self | d ~ $slides$step }
}
