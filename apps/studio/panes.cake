// 画面の 3 つの部分: ソース、コンソール、画像
use `swing`
use java.awt.Color
use java.awt.Component
use java.awt.image.BufferedImage
use java.util.concurrent.atomic.AtomicInteger
use javax.swing.JTextArea
use javax.swing.JTextPane
use javax.swing.text.SimpleAttributeSet
use javax.swing.text.StyleConstants

// 画面の部分に共通のもの
let Pane: trait {
    let caption@Self -> String
    let tools@Self -> Seq<Component>                    // 帯に並べるボタン
    let body@Self -> Component

    // 上に名前とボタン、下に中身
    let view: { self |
        let head: (" " + self$caption + "  ") ~ javax.swing.JLabel
        ((head ~ self$tools$prepend) ~ Swing.bar, self$body) ~ Swing.framed
    }
}

// ---------- ソース ----------

let Editor: [area@JTextArea, actions@Seq<Component>] {
    @Pane {
        impl let caption: { self | "ソース" }
        impl let tools: { self | $actions }
        impl let body: { self | $area ~ Swing.scroll }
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
        impl let tools: { self | (("消去", { e | self$clear }) ~ Swing.button) ~ seq }
        impl let body: { self | $area ~ Swing.scroll }
    }
    let clear: { self | "" ~ $area$setText; unit }

    let print: { entry@Entry, self |
        entry ~ match {
            Input[name] => ("> " + name + "\n", (37, 99, 235) ~ Color) ~ self$write
            Text[s] => (s, (25, 25, 25) ~ Color) ~ self$write
            Value[v] => ((v ~ str) + "\n", (0, 122, 80) ~ Color) ~ self$write
            Error[m] => ("エラー: " + m + "\n", (200, 30, 30) ~ Color) ~ self$write
        }
    }
    let write: { s@String, color@Color, self |
        let style: unit ~ SimpleAttributeSet
        (style, color) ~ StyleConstants.setForeground
        let doc: $area$getDocument
        (doc$getLength, s, style) ~ doc$insertString
        doc$getLength ~ $area$setCaretPosition
        unit
    }
}

// ---------- 画像 ----------

// これまでの画像を覚えておき、◀ ▶ で行き来する
let Gallery: [picture@Swing.ImageView, images@Builder, index@AtomicInteger, save@Function] {
    @Pane {
        impl let caption: { self | "画像" }
        impl let tools: { self |
            (("◀", { e | -1 ~ self$move }) ~ Swing.button,
             ("▶", { e | 1 ~ self$move }) ~ Swing.button,
             ("画像を保存", { e | self$images$isEmpty ~ if { unit } { self$current ~ self$save } }) ~ Swing.button) ~ seq
        }
        impl let body: { self | $picture }
    }
    let current: { self | $index$get ~ $images$get }
    let add: { img@BufferedImage, self |
        img ~ $images$add
        ($images$size - 1) ~ self$show
    }
    let move: { d@Int, self |
        let i: $index$get + d
        (i >= 0) && (i < $images$size) ~ if { i ~ self$show }
        unit
    }
    let show: { i@Int, self |
        i ~ $index$set
        self$current ~ $picture$display
        unit
    }
}
