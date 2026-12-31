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
use javax.swing.plaf.basic.BasicScrollBarUI
use javax.swing.text.JTextComponent
use javax.swing.undo.UndoManager
use java.util.concurrent.atomic.AtomicReference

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

    // 部品 c が自分で使うキーを、外側の bindKey に譲る（文字の欄の "ctrl LEFT" など）
    let releaseKey: { key@String, c@JComponent |
        (key ~ KeyStroke.getKeyStroke, "none") ~ c$getInputMap$put
        unit
    }

    // ---------- 配色 ----------

    // 細いスクロールバー（両端のボタンはない）
    let SlimScrollBar: [thumb@Color, track@Color] <- BasicScrollBarUI[] {
        impl let paintTrack: { g@Graphics2D, c@JComponent, r@Rectangle, self |
            $track ~ g$setColor
            r ~ g$fill
            unit
        }
        impl let paintThumb: { g@Graphics2D, c@JComponent, r@Rectangle, self |
            $thumb ~ g$setColor
            g ~ smooth
            ((r$getX + 2, r$getY + 2, r$getWidth - 4, r$getHeight - 4, 7, 7) ~ java.awt.geom.RoundRectangle2D.Double) ~ g$fill
            unit
        }
        impl let createDecreaseButton: { direction, self | unit ~ noButton }
        impl let createIncreaseButton: { direction, self | unit ~ noButton }
    }
    let noButton@Unit -> JButton: { u |
        let b: unit ~ JButton
        (0, 0) ~ Dimension ~ b$setPreferredSize
        b
    }
    let smooth: { g@Graphics2D |
        (RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON) ~ g$setRenderingHint
        unit
    }

    // 配色。どの関数も、部品に色を付けて、その部品を返す
    let Theme: [
        surface@Color, bar@Color,          // 文字の欄の背景、帯や境目の背景
        ink@Color, muted@Color,            // 文字、控えめな文字
        accent@Color, selection@Color      // 目立たせる所、選んでいる文字の背景
    ] {
        let text: { a@JTextComponent, self |
            $surface ~ a$setBackground
            $ink ~ a$setForeground
            $accent ~ a$setCaretColor
            $selection ~ a$setSelectionColor
            $ink ~ a$setSelectedTextColor
            ((8, 10, 8, 10) ~ BorderFactory.createEmptyBorder) ~ a$setBorder
            a
        }
        let scroll: { s@JScrollPane, self |
            (unit ~ BorderFactory.createEmptyBorder) ~ s$setBorder
            $surface ~ s$getViewport$setBackground
            $surface ~ s$setBackground
            (s$getVerticalScrollBar, s$getHorizontalScrollBar) ~ seq ~ for { b@JScrollBar |
                (($muted, $surface) ~ SlimScrollBar) ~ b$setUI
                (11, 11) ~ Dimension ~ b$setPreferredSize
            }
            s
        }
        // 枠のないボタン。マウスを載せると色が変わる
        let button: { b@JButton, self |
            false ~ b$setContentAreaFilled
            false ~ b$setBorderPainted
            false ~ b$setOpaque
            $ink ~ b$setForeground
            (Cursor.HAND_CURSOR ~ Cursor.getPredefinedCursor) ~ b$setCursor
            ({ e | (b$getModel$isRollover ~ if { $accent } { $ink }) ~ b$setForeground } ~ Changed) ~ b$addChangeListener
            b
        }
        let label: { l@JLabel, self | $muted ~ l$setForeground; l }
        let toolbar: { b@JToolBar, self |
            true ~ b$setOpaque
            $bar ~ b$setBackground
            ((4, 6, 4, 6) ~ BorderFactory.createEmptyBorder) ~ b$setBorder
            b
        }
        let split: { p@JSplitPane, self |
            let ui: unit ~ javax.swing.plaf.basic.BasicSplitPaneUI
            ui ~ p$setUI
            (unit ~ BorderFactory.createEmptyBorder) ~ ui$getDivider$setBorder
            (unit ~ BorderFactory.createEmptyBorder) ~ p$setBorder
            $bar ~ p$setBackground
            6 ~ p$setDividerSize
            p
        }
    }
    let Changed: [f@Function] {
        @javax.swing.event.ChangeListener { impl let stateChanged: { e, self | e ~ $f; unit } }
    }
    // 暗い配色
    let dark: ((30, 34, 45) ~ Color, (22, 25, 34) ~ Color, (220, 226, 238) ~ Color,
        (128, 138, 160) ~ Color, (110, 180, 255) ~ Color, (56, 78, 122) ~ Color) ~ Theme

    // ---------- 画像 ----------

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
        k >= 0.5 || (img$getWidth < 4) || (img$getHeight < 4) ~ if { img } { (img ~ halve, k * 2.0) ~ shrink }
    }
    let halve@BufferedImage -> BufferedImage: { img |
        let half: (img$getWidth / 2, img$getHeight / 2, BufferedImage.TYPE_INT_ARGB) ~ BufferedImage
        let g: half$createGraphics
        (RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR) ~ g$setRenderingHint
        (img, 0, 0, half$getWidth, half$getHeight, unit ~ JPanel) ~ g$drawImage
        g$dispose
        half
    }
    let imageView: { u | unit ~ Builder ~ ImageView }

    // ---------- 画像を円弧に並べる ----------

    // 1 枚の画像。動かす間に何度も縮めなくてよいように、半分ずつ縮めたものを持っておく（先頭が元の画像）
    let Slide: [levels@Seq<BufferedImage>] {
        let image: { self | $levels#0 }
        // 幅 w ピクセルで描くのに使う画像（w より小さくならない、いちばん小さいもの）
        let forWidth: { w@Double, self |
            var i: 0
            loop {
                let more: i + 1 < $levels$size ~ if { (($levels#(i + 1))$getWidth) >= w } { false }
                more ~ if { i: i + 1 }
                more
            }
            $levels#i
        }
    }
    let slide@BufferedImage -> Slide: { img |
        let levels: unit ~ Builder
        img ~ levels$add
        var last@BufferedImage: img
        loop {
            let more: last$getWidth >= 128 && (last$getHeight >= 4)
            more ~ if { last: last ~ halve; last ~ levels$add }
            more
        }
        levels$build ~ Slide
    }

    // from から to への動き。はじめは速く、だんだん遅くなって止まる
    let slideMillis: 420.0
    let Motion: [from@Double, to@Int, start@Long] {
        let rest: { now@Long, self | (0.0, 1.0 - (now - $start) / 1000000.0 / slideMillis) ~ java.lang.Math.max }   // 残りの割合
        let at: { now@Long, self |
            let r: now ~ self$rest
            $to - ($to - $from) * r * r * r
        }
    }

    // 画像を円弧の上に並べて見せる。選んだ画像は大きく、前後の画像は左右に小さく半透明で描く。
    // 選び直すと、円弧に沿って動く。小さい画像を押しても選べる。
    //   let c: (Swing.dark) ~ Swing.carousel
    //   img ~ c$push;  1 ~ c$step;  c$current
    let Carousel: [slides@Builder, motion@AtomicReference, timer@Timer, theme@Theme] <- JPanel[] {
        let count: { self | $slides$size }
        let slideAt: { i@Int, self | let s@Slide: i ~ $slides$get; s }
        let moving: { self | let m@Motion: $motion$get; m }
        let index: { self | self$moving$to }                   // 選んでいる画像の番号
        let current: { self | (self$index ~ self$slideAt)$image }
        let position: { self | (unit ~ java.lang.System.nanoTime) ~ self$moving$at }

        // 画像を足して、それを選ぶ
        let push: { img@BufferedImage, self |
            (img ~ slide) ~ $slides$add
            (self$count - 1) ~ self$select
        }
        let select: { i@Int, self |
            (i >= 0) && (i < self$count) ~ if {
                let from@Double: self$count = 1 ~ if { i ~ toDouble } { self$position }
                ((from, i, unit ~ java.lang.System.nanoTime) ~ Motion) ~ $motion$set
                $timer$start
                self$repaint
            }
            unit
        }
        let step: { d@Int, self | (self$index + d) ~ self$select }
        // 動いている間、くり返し呼ばれる
        let tick: { self |
            (((unit ~ java.lang.System.nanoTime) ~ self$moving$rest) <= 0.0) ~ if { $timer$stop }
            self$repaint
            unit
        }

        // 選んだ場所から d 枚ずれた画像の場所: 1 枚で 60 度、円弧を回る
        let place: { img@BufferedImage, d@Double, self |
            let w: $getWidth * 1.0
            let h: $getHeight * 1.0
            let angle: d * java.lang.Math.PI / 3.0
            let down: 2.0 * (1.0 - (angle ~ java.lang.Math.cos))           // 中央で 0、1 枚ずれると 1
            let side: (1.0, down) ~ java.lang.Math.min
            let k: (1.0, ((0.94 - 0.62 * side) * w / img$getWidth, (0.60 - 0.34 * side) * h / img$getHeight) ~ java.lang.Math.min) ~ java.lang.Math.min
            let iw: img$getWidth * k
            let ih: img$getHeight * k
            let cx: w / 2.0 + (angle ~ java.lang.Math.sin) / ((java.lang.Math.PI / 3.0) ~ java.lang.Math.sin) * 0.325 * w
            let cy: 0.37 * h + 0.44 * h * down
            (cx - iw / 2.0, cy - ih / 2.0, iw, ih) ~ java.awt.geom.Rectangle2D.Double
        }
        // 前後の画像は半透明。2 枚ずれると見えなくなる
        let opacity: { d@Double, self |
            let a: d ~ java.lang.Math.abs
            a <= 1.0 ~ if { 1.0 - 0.55 * a } { (0.0, 0.45 * (2.0 - a)) ~ java.lang.Math.max }
        }

        impl let paintComponent: { g0, self |
            g0 ~ super$paintComponent
            let g@Graphics2D: g0$create
            g ~ smooth
            (RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR) ~ g$setRenderingHint
            let p: self$position
            // 中央から遠い画像を先に描き、近い画像を手前に重ねる
            let near: { i@Int | ((i - p) ~ java.lang.Math.abs) < 2.0 } ~ (0..<self$count)$filter ~ collect
            ({ i@Int | -((i - p) ~ java.lang.Math.abs) } ~ near$sortBy) ~ for { i@Int | (g, i ~ self$slideAt, i - p) ~ self$paintSlide }
            g$dispose
            unit
        }
        let paintSlide: { g@Graphics2D, s@Slide, d@Double, self |
            let r: (s$image, d) ~ self$place
            let a: d ~ self$opacity
            // 影
            Color.BLACK ~ g$setColor
            (AlphaComposite.SRC_OVER, (a * 0.05) ~ toFloat) ~ AlphaComposite.getInstance ~ g$setComposite
            8 ~ repeat { i |
                ((r$getX - i, r$getY - i + 3.0, r$getWidth + 2.0 * i, r$getHeight + 2.0 * i, 8.0 + 2.0 * i, 8.0 + 2.0 * i) ~ java.awt.geom.RoundRectangle2D.Double) ~ g$fill
            }
            (AlphaComposite.SRC_OVER, a ~ toFloat) ~ AlphaComposite.getInstance ~ g$setComposite
            let img: (r$getWidth * g$getTransform$getScaleX) ~ s$forWidth
            (img, r$getX ~ round, r$getY ~ round, r$getWidth ~ round, r$getHeight ~ round, self) ~ g$drawImage
            unit
        }
        // 押された場所にある前後の画像を選ぶ
        let press: { x@Int, y@Int, self |
            let hit: { d@Int |
                let i: self$index + d
                (i >= 0) && (i < self$count) ~ if {
                    (x ~ toDouble, y ~ toDouble) ~ ((((i ~ self$slideAt)$image, d ~ toDouble) ~ self$place)$contains<Double, Double>)
                } { false }
            }
            self$count = 0 || (0 ~ hit) ~ if { unit } {
                -1 ~ hit ~ if { -1 ~ self$step } { 1 ~ hit ~ if { 1 ~ self$step } { unit } }
            }
            unit
        }
    }
    let Pressed: [f@Function] <- MouseAdapter[] {
        impl let mousePressed: { e, self | e ~ $f; unit }
    }
    let carousel: { theme@Theme |
        let timer: (15, { e | unit } ~ Task) ~ Timer
        let c: (unit ~ Builder, ((0.0, 0, 0 ~ toLong) ~ Motion) ~ AtomicReference<_>, timer, theme) ~ Carousel
        ({ e | c$tick } ~ Task) ~ timer$addActionListener
        ({ e@MouseEvent | (e$getX, e$getY) ~ c$press } ~ Pressed) ~ c$addMouseListener
        theme$surface ~ c$setBackground
        c
    }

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
