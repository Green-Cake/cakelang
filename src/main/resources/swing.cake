// 画面（Java の Swing）を作るための部品。use `swing` で使う。
//
//   let ok: ("実行", { e | "押された" ~ outln }) ~ Swing.button
//   let win: ("題名", ok, 400, 300, { true }) ~ Swing.window
//   { true ~ win$setVisible } ~ Swing.later
//
// 部品はどれも Java の値なので、足りない設定は b$setEnabled のように直接呼べる。
// 画面の部品は、画面のスレッド（イベントディスパッチスレッド）でだけ触る。ほかのスレッドからは Swing.later に渡す。

use java.awt.*
use java.awt.event.*
use java.awt.image.BufferedImage
use javax.swing.*
use javax.swing.filechooser.FileNameExtensionFilter
use javax.swing.undo.UndoManager

namespace Swing {

    // ---------- 動作 ----------

    // Cake の関数を、Java の Runnable と ActionListener として渡すためのもの
    let Task: [f@Function] {
        @java.lang.Runnable { impl let run: { self | unit ~ $f; unit } }
        @ActionListener { impl let actionPerformed: { e, self | e ~ $f; unit } }
    }

    // 画面のスレッドで、あとから実行する（どのスレッドからでも呼べる）
    let later: { f | (f ~ Task) ~ EventQueue.invokeLater }

    // 部品の見た目を OS に合わせる（部品を作る前に呼ぶ）
    let nativeLook: { u | (unit ~ UIManager.getSystemLookAndFeelClassName) ~ UIManager.setLookAndFeel<String> }

    // ---------- 部品 ----------

    let mono: { size@Int | (Font.MONOSPACED, Font.PLAIN, size) ~ Font }

    // 押すと f を呼ぶボタン。押しても、入力中の場所は変わらない
    let button: { text, f |
        let b: (text ~ str) ~ JButton
        (f ~ Task) ~ b$addActionListener
        false ~ b$setFocusable
        b
    }

    // 部品を横に並べた帯
    let bar: { items |
        let b: unit ~ JToolBar
        false ~ b$setFloatable
        items ~ for { c@Component | c ~ b$add }
        b
    }

    // スクロールできるようにする
    let scroll: { c@Component | c ~ JScrollPane }

    // 境目を動かせる 2 分割。ratio は左（上）の割合
    let columns: { left, right, ratio | (JSplitPane.HORIZONTAL_SPLIT, left, right, ratio) ~ split }
    let rows: { top, bottom, ratio | (JSplitPane.VERTICAL_SPLIT, top, bottom, ratio) ~ split }
    let split: { direction@Int, a@Component, b@Component, ratio@Double |
        // 中身の大きさによらず、はじめから ratio のとおりに分ける
        (a, b) ~ seq ~ for { c@Component |
            (1, 1) ~ Dimension ~ c$setPreferredSize
            (1, 1) ~ Dimension ~ c$setMinimumSize
        }
        let p: (direction, a, b) ~ JSplitPane
        ratio ~ p$setResizeWeight
        true ~ p$setContinuousLayout
        p
    }

    // 上に帯、残りに中身
    let framed: { north@Component, center@Component |
        let p: (unit ~ BorderLayout) ~ JPanel
        (north, BorderLayout.NORTH) ~ p$add
        (center, BorderLayout.CENTER) ~ p$add
        p
    }

    // 等幅の文字を書く欄。Ctrl+Z / Ctrl+Y で取り消しとやり直しができる
    let textArea: { fontSize@Int |
        let a: unit ~ JTextArea
        (fontSize ~ mono) ~ a$setFont
        4 ~ a$setTabSize
        let undo: unit ~ UndoManager
        undo ~ a$getDocument$addUndoableEditListener
        ("ctrl Z", { e | undo$canUndo ~ if { undo$undo } }, a) ~ bindKey
        ("ctrl Y", { e | undo$canRedo ~ if { undo$redo } }, a) ~ bindKey
        a
    }

    // 部品 c（とその中）に入力の焦点があるとき、キー（"ctrl S" など）で f を呼ぶ
    let bindKey: { key@String, f, c@JComponent |
        (f ~ Task, key ~ KeyStroke.getKeyStroke, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT) ~ c$registerKeyboardAction
        unit
    }

    // 画像を、縦横の比を保って枠いっぱいに表示する（元より大きくはしない）。画像は display で替える
    let ImageView: [images@Builder] <- JPanel[] {
        let display: { img@BufferedImage, self | $images$clear; img ~ $images$add; self$repaint; unit }
        let clear: { self | $images$clear; self$repaint; unit }
        impl let paintComponent: { g, self |
            g ~ super$paintComponent
            ($images$isEmpty ~ not) ~ if { (g, 0 ~ $images$get) ~ self$paintImage }
            unit
        }
        let paintImage: { g@Graphics2D, img@BufferedImage, self |
            let k: (1.0, (($getWidth - 16) * 1.0 / img$getWidth, ($getHeight - 16) * 1.0 / img$getHeight) ~ java.lang.Math.min) ~ java.lang.Math.min
            let w: (img$getWidth * k) ~ toInt
            let h: (img$getHeight * k) ~ toInt
            (RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR) ~ g$setRenderingHint
            ((img, k * g$getTransform$getScaleX) ~ shrink, ($getWidth - w) / 2, ($getHeight - h) / 2, w, h, self) ~ g$drawImage
            unit
        }
    }
    // k 倍に縮めて描く前の画像。半分より小さくするときは、文字が欠けないように半分ずつ縮めておく
    let shrink@BufferedImage -> Double -> BufferedImage: { img, k |
        k >= 0.5 || (img$getWidth < 4) || (img$getHeight < 4) ~ if { img } {
            let half: (img$getWidth / 2, img$getHeight / 2, BufferedImage.TYPE_INT_ARGB) ~ BufferedImage
            let g: half$createGraphics
            (RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR) ~ g$setRenderingHint
            (img, 0, 0, half$getWidth, half$getHeight, unit ~ JPanel) ~ g$drawImage
            g$dispose
            (half, k * 2.0) ~ shrink
        }
    }
    let imageView: { u | unit ~ Builder ~ ImageView }

    // ---------- 窓と、ファイルを選ぶ画面 ----------

    // 閉じるボタンを押すと canClose を呼び、true ならプログラムを終える窓
    let CloseGuard: [canClose@Function, frame@JFrame] <- WindowAdapter[] {
        impl let windowClosing: { e, self |
            (unit ~ $canClose) ~ if { $frame$dispose; 0 ~ java.lang.System.exit }
            unit
        }
    }
    let window: { title@String, content@Component, w@Int, h@Int, canClose |
        let f: title ~ JFrame
        WindowConstants.DO_NOTHING_ON_CLOSE ~ f$setDefaultCloseOperation
        (canClose, f) ~ CloseGuard ~ f$addWindowListener
        (content, BorderLayout.CENTER) ~ f$add
        (w, h) ~ f$setSize
        true ~ f$setLocationByPlatform
        f
    }

    // ファイルを選ぶ画面。ext は拡張子（いくつもあれば "png,jpg" のように書く）。選んだファイルのパスか、取り消したら Maybe.Null
    //   ("Cake のソース", "cake", owner) ~ Swing.chooseOpen
    let chooseOpen: { what@String, ext@String, owner@Component |
        let c: (what, ext) ~ chooser
        ((owner ~ c$showOpenDialog) = JFileChooser.APPROVE_OPTION) ~ if { c$getSelectedFile$getPath }
    }
    // 保存先を選ぶ。拡張子がなければ付け、すでにあるファイルなら上書きしてよいか尋ねる
    let chooseSave: { what@String, ext@String, owner@Component |
        let c: (what, ext) ~ chooser
        ((owner ~ c$showSaveDialog) = JFileChooser.APPROVE_OPTION) ~ if {
            let p0: c$getSelectedFile$getPath
            let p: ("." ~ c$getSelectedFile$getName$contains) ~ if { p0 } { p0 + "." + (("," ~ ext$split<String>)#0) }
            ((p ~ java.io.File<String>)$exists ~ not) || ((p + " を上書きしますか？", owner) ~ confirm) ~ if { p ~ Maybe.Value } { Maybe.Null }
        } { Maybe.Null }
    }
    let chooser: { what@String, ext@String |
        let c: ("." ~ java.io.File<String>) ~ JFileChooser
        (what, "," ~ ext$split<String>) ~ FileNameExtensionFilter ~ c$setFileFilter
        c
    }

    // はい / いいえ を尋ねる
    let confirm: { message@String, owner@Component |
        ((owner, message, "確認", JOptionPane.YES_NO_OPTION) ~ JOptionPane.showConfirmDialog) = JOptionPane.YES_OPTION
    }
    let alert: { message@String, owner@Component |
        (owner, message, "エラー", JOptionPane.ERROR_MESSAGE) ~ JOptionPane.showMessageDialog
        unit
    }
}
