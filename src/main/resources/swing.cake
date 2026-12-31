// 画面（Java の Swing）を作るための部品。use `swing` で使う。
//
//   let ok: ("実行", { e | "押された" ~ outln }) ~ Swing.button
//   let win: ("題名", ok, 400, 300, { true }) ~ Swing.window
//   { true ~ win$setVisible } ~ Swing.later
//
// OS の枠を使わない窓は Swing.appWindow、それに合わせた確認とファイル選択は Swing.dialogs。
// 部品はどれも Java の値なので、足りない設定は b$setEnabled のように直接呼べる。
// 画面の部品は、画面のスレッド（イベントディスパッチスレッド）でだけ触る。ほかのスレッドからは Swing.later に渡す。

use java.awt.*
use java.awt.event.*
use java.awt.image.BufferedImage
use javax.swing.*
use javax.swing.plaf.basic.BasicScrollBarUI
use javax.swing.text.JTextComponent
use javax.swing.undo.UndoManager
use java.util.concurrent.atomic.AtomicReference

namespace Swing {

    // ---------- 動作 ----------

    // Cake の関数を、Java の Runnable、ActionListener などとして渡すためのもの
    let Task: [f@Function] {
        @java.lang.Runnable { impl let run: { self | unit ~ $f; unit } }
        @ActionListener { impl let actionPerformed: { e, self | e ~ $f; unit } }
        @javax.swing.event.ListSelectionListener { impl let valueChanged: { e, self | e ~ $f; unit } }
        @java.beans.PropertyChangeListener { impl let propertyChange: { e, self | e ~ $f; unit } }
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
        ("ctrl Z", { e | undo$canUndo ~ if { undo$undo$get } }, a) ~ bindKey
        ("ctrl Y", { e | undo$canRedo ~ if { undo$redo$get } }, a) ~ bindKey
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

    // ---------- 窓 ----------

    // 閉じるボタンを押すと canClose を呼び、true ならプログラムを終える窓
    let CloseGuard: [canClose@Function, frame@JFrame] <- WindowAdapter[] {
        impl let windowClosing: { e, self |
            (unit ~ $canClose) ~ if { $frame$dispose; 0 ~ java.lang.System.exit }
            unit
        }
    }
    let window: { title@String, content@Component, w@Int, h@Int, canClose |
        let f: (title ~ JFrame)$get
        WindowConstants.DO_NOTHING_ON_CLOSE ~ f$setDefaultCloseOperation
        (canClose, f) ~ CloseGuard ~ f$addWindowListener
        (content, BorderLayout.CENTER) ~ f$add
        (w, h) ~ f$setSize
        true ~ f$setLocationByPlatform
        f
    }

    // ---------- OS の枠を使わない窓 ----------

    // マウスの動き。onMouse で、部品 c の上での動きをまとめて f に渡す
    let Mouse: enum {
        Press[e@MouseEvent]
        Drag[e@MouseEvent]
        Release[e@MouseEvent]
        Move[e@MouseEvent]
        Exit[e@MouseEvent]
    }
    let MouseInput: [f@Function] <- MouseAdapter[] {
        impl let mousePressed: { e, self | e ~ Mouse.Press ~ $f; unit }
        impl let mouseDragged: { e, self | e ~ Mouse.Drag ~ $f; unit }
        impl let mouseReleased: { e, self | e ~ Mouse.Release ~ $f; unit }
        impl let mouseMoved: { e, self | e ~ Mouse.Move ~ $f; unit }
        impl let mouseExited: { e, self | e ~ Mouse.Exit ~ $f; unit }
    }
    let onMouse: { c@Component, f |
        let m: f ~ MouseInput
        m ~ c$addMouseListener
        m ~ c$addMouseMotionListener
        unit
    }

    // 窓や画面の場所と大きさ
    let Box: [x@Int, y@Int, w@Int, h@Int] {
        let of@Rectangle -> Self: { r | (r$getX ~ toInt, r$getY ~ toInt, r$getWidth ~ toInt, r$getHeight ~ toInt) ~ Self }
        // 部品（か窓）を、この場所に置く
        let place@Component -> Self -> Unit: { c, self | ($x, $y, $w, $h) ~ c$setBounds<Int, Int, Int, Int>; unit }
    }

    // 窓の端のうち、マウスがつかんでいる所
    let Edges: [left@Bool, right@Bool, top@Bool, bottom@Bool] {
        let any@Self -> Bool: { self | $left || $right || $top || $bottom }
        let cursor@Self -> Int: { self |
            $top ~ if { $left ~ if { Cursor.NW_RESIZE_CURSOR } { $right ~ if { Cursor.NE_RESIZE_CURSOR } { Cursor.N_RESIZE_CURSOR } } } {
                $bottom ~ if { $left ~ if { Cursor.SW_RESIZE_CURSOR } { $right ~ if { Cursor.SE_RESIZE_CURSOR } { Cursor.S_RESIZE_CURSOR } } } {
                    $left ~ if { Cursor.W_RESIZE_CURSOR } { $right ~ if { Cursor.E_RESIZE_CURSOR } { Cursor.DEFAULT_CURSOR } }
                }
            }
        }
        // 端を (dx, dy) だけ動かしたときの窓の場所。least より小さくはならず、つかんでいない端は動かない
        let resize@Box -> Int -> Int -> Dimension -> Self -> Box: { b, dx, dy, least, self |
            let w: (b$w + ($left ~ if { -dx } { $right ~ if { dx } { 0 } }), least$getWidth ~ toInt) ~ java.lang.Math.max
            let h: (b$h + ($top ~ if { -dy } { $bottom ~ if { dy } { 0 } }), least$getHeight ~ toInt) ~ java.lang.Math.max
            (b$x + ($left ~ if { b$w - w } { 0 }), b$y + ($top ~ if { b$h - h } { 0 }), w, h) ~ Box
        }
    }
    let grip: 5                                    // 窓の端の、つかめる幅
    // 大きさ w x h の窓の (x, y) にある端。角の近くは、斜めに動かせる
    let edgesAt@Int -> Int -> Int -> Int -> Edges: { x, y, w, h |
        let near: { d@Int | d < grip }
        let corner: { d@Int | d < 16 }
        let side: (x ~ near) || ((w - 1 - x) ~ near)
        let level: (y ~ near) || ((h - 1 - y) ~ near)
        let l: { d@Int, onOther@Bool | (d ~ near) || (onOther && (d ~ corner)) }
        ((x, level) ~ l, (w - 1 - x, level) ~ l, (y, side) ~ l, (h - 1 - y, side) ~ l) ~ Edges
    }

    // タイトルバーのボタンが使う、窓の操作
    let Framed: trait {
        let colors@Self -> Theme
        let active@Self -> Bool                        // 入力を受け付けている窓か
        let close@Self -> Unit
        let minimize@Self -> Unit: { self | unit }
        let maximized@Self -> Bool: { self | false }
        let toggle@Self -> Unit: { self | unit }       // 最大化するか、元に戻す
    }
    // 窓の縁: 細い線と、その内側のつかめる所
    let outline: { p@JComponent, theme@Theme |
        let g: grip - 1
        (theme$selection ~ BorderFactory.createLineBorder<Color>, (g, g, g, g) ~ BorderFactory.createEmptyBorder) ~ BorderFactory.createCompoundBorder ~ p$setBorder
        unit
    }

    // OS の枠がなく、タイトルバーも配色に合わせて描く窓。appWindow で作る。
    //   タイトルバー … 引いて移動、ダブルクリックで最大化。画面の上の端まで引いても最大化する
    //   窓の端       … 引いて大きさを変える
    // normal は、最大化している間だけ、元の場所を持つ
    let AppWindow: [caption@String, theme@Theme, normal@AtomicReference] <- JFrame[caption] {
        @Framed {
            impl let colors: { self | $theme }
            impl let active: { self | self$isActive }
            impl let close: { self | (self, WindowEvent.WINDOW_CLOSING) ~ WindowEvent ~ self$dispatchEvent; unit }
            impl let minimize: { self | JFrame.ICONIFIED ~ self$setExtendedState; unit }
            impl let maximized: { self | self$before != Maybe.Null }
            impl let toggle: { self | self$maximized ~ if { self$restore } { self$maximize } }
        }
        let before@Self -> Box?: { self | $normal$get }
        let box@Self -> Box: { self | self$getBounds ~ Box.of }
        // 画面のうち、タスクバーを除いた所。タスクバーが隠れているときは、下に出てこられるように 1 ピクセル空ける
        let workArea@Self -> Box: { self |
            let screen@GraphicsConfiguration: self$getGraphicsConfiguration
            let b: screen$getBounds ~ Box.of
            let taskbar: (screen ~ self$getToolkit$getScreenInsets)$get ~ javax.swing.border.EmptyBorder<Insets>
            let r: ((self, taskbar, b$x, b$y, b$w, b$h) ~ javax.swing.border.AbstractBorder.getInteriorRectangle) ~ Box.of
            r = b ~ if { (b$x, b$y, b$w, b$h - 1) ~ Box } { r }
        }
        let maximize@Self -> Unit: { self |
            self$maximized ~ if { unit } {
                let b: self$box
                let area: self$workArea
                // 戻したときに、タイトルバーが画面の上に出ないようにする
                ((b$x, (b$y, area$y) ~ java.lang.Math.max, b$w, b$h) ~ Box ~ Maybe.Value) ~ $normal$set
                self ~ area$place
                self$frameChanged
            }
        }
        let restore@Self -> Unit: { self |
            self$before ~ match {
                Value[r] => {
                    Maybe.Null ~ $normal$set
                    self ~ r$place
                    self$frameChanged
                }
                Null => unit
            }
        }
        // 端の線とつかむ所は、最大化している間はない
        let frameChanged@Self -> Unit: { self |
            let p@JComponent: self$getContentPane
            self$maximized ~ if { (unit ~ BorderFactory.createEmptyBorder) ~ p$setBorder } {
                (p, $theme) ~ outline
            }
            self$validate
            self$repaint
            unit
        }

        // タイトルバーを引く。最大化していれば、元の大きさに戻してから動かす
        let dragBar@Component -> Self -> Unit: { bar, self |
            var from@Point?: Maybe.Null              // 押した場所（画面の座標）
            var moved: false
            (bar, { m@Mouse | m ~ match {
                Press[e] => {
                    moved: false
                    (e ~ SwingUtilities.isLeftMouseButton) ~ if {
                        e$getClickCount = 2 ~ if { from: Maybe.Null; self$toggle } { from: e$getLocationOnScreen ~ Maybe.Value }
                    }
                    unit
                }
                Drag[e] => from ~ match {
                    Value[p] => {
                        let now@Point: e$getLocationOnScreen
                        // 少し動いただけなら、押しただけとみなす
                        moved || ((now ~ p$distance<java.awt.geom.Point2D>) > 4.0) ~ if {
                            moved: true
                            self$maximized ~ if {
                                // つかんでいる所の、横の割合を保つ
                                let ratio: ((p$getX ~ toInt) - self$getX) * 1.0 / self$getWidth
                                let top: (p$getY ~ toInt) - self$getY
                                self$restore
                                ((now$getX ~ toInt) - ((self$getWidth * ratio) ~ toInt), (now$getY ~ toInt) - top) ~ self$setLocation<Int, Int>
                            } { (self$getX + (now$getX ~ toInt) - (p$getX ~ toInt), self$getY + (now$getY ~ toInt) - (p$getY ~ toInt)) ~ self$setLocation<Int, Int> }
                            from: now ~ Maybe.Value
                        }
                        unit
                    }
                    Null => unit
                }
                Release[e] => {
                    moved && (e$getYOnScreen <= self$workArea$y) ~ if { self$maximize }
                    from: Maybe.Null
                    moved: false
                    unit
                }
                _ => unit
            } }) ~ onMouse
        }

        // 窓の端を引いて、大きさを変える。p は窓の中身（端の所だけが見えている）
        let dragEdges@Component -> Self -> Unit: { p, self |
            var edges: (false, false, false, false) ~ Edges
            var startX: 0
            var startY: 0
            var bounds: self$box
            let find: { e@MouseEvent |
                self$maximized ~ if { (false, false, false, false) ~ Edges } { (e$getX, e$getY, p$getWidth, p$getHeight) ~ edgesAt }
            }
            (p, { m@Mouse | m ~ match {
                Move[e] => { ((e ~ find)$cursor ~ Cursor.getPredefinedCursor) ~ p$setCursor; unit }
                // 中の部品は、端のカーソルを引き継ぐので、離れたら戻す
                Exit[e] => { edges$any ~ if { unit } { (Cursor.DEFAULT_CURSOR ~ Cursor.getPredefinedCursor) ~ p$setCursor }; unit }
                Press[e] => {
                    (e ~ SwingUtilities.isLeftMouseButton) ~ if {
                        edges: e ~ find
                        startX: e$getXOnScreen
                        startY: e$getYOnScreen
                        bounds: self$box
                    }
                    unit
                }
                Drag[e] => {
                    edges$any ~ if {
                        self ~ ((bounds, e$getXOnScreen - startX, e$getYOnScreen - startY, self$getMinimumSize) ~ edges$resize)$place
                        self$validate
                    }
                    unit
                }
                Release[e] => {
                    edges: (false, false, false, false) ~ Edges
                    (Cursor.DEFAULT_CURSOR ~ Cursor.getPredefinedCursor) ~ p$setCursor
                    unit
                }
            } }) ~ onMouse
        }
    }

    // タイトルバーの右のボタン
    let WindowAction: enum {
        Minimize {
            impl let tip: "最小化"
            impl let act: { w, self | w$minimize }
            impl let draw: { g, w, self | (0, 5, 10, 5) ~ g$drawLine; unit }
        }
        Maximize {
            impl let tip: "最大化 / 元に戻す"
            impl let act: { w, self | w$toggle }
            impl let draw: { g, w, self |
                w$maximized ~ if {
                    (0, 2, 8, 8) ~ g$drawRect
                    (2, 2, 2, 0) ~ g$drawLine
                    (2, 0, 10, 0) ~ g$drawLine
                    (10, 0, 10, 8) ~ g$drawLine
                    (10, 8, 8, 8) ~ g$drawLine
                } { (0, 0, 10, 10) ~ g$drawRect }
                unit
            }
        }
        Close {
            impl let tip: "閉じる"
            impl let act: { w, self | w$close }
            impl let draw: { g, w, self | (0, 0, 10, 10) ~ g$drawLine; (0, 10, 10, 0) ~ g$drawLine; unit }
            impl let hover: { t, self | (232, 65, 80) ~ Color }
        }

        let tip@String
        let act@Framed -> Self -> Unit
        let draw@Graphics2D -> Framed -> Self -> Unit          // 10 x 10 の中に描く
        let hover@Theme -> Self -> Color: { t, self | t$selection }   // マウスを載せたときの背景
    }
    let WindowButton: [action@WindowAction, window@Framed] <- JButton[] {
        impl let paintComponent: { g0, self |
            let g@Graphics2D: g0$create
            let t: $window$colors
            let over: self$getModel$isRollover
            (over ~ if { t ~ $action$hover } { t$bar }) ~ g$setColor
            (0, 0, $getWidth, $getHeight) ~ g$fillRect
            g ~ smooth
            (RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE) ~ g$setRenderingHint
            (over ~ if { Color.WHITE } { $window$active ~ if { t$ink } { t$muted } }) ~ g$setColor
            (($getWidth - 10) / 2 + 0.5, ($getHeight - 10) / 2 + 0.5) ~ g$translate<Double, Double>
            (g, $window) ~ $action$draw
            g$dispose
            unit
        }
    }
    let windowButton: { action@WindowAction, w@Framed |
        let b: (action, w) ~ WindowButton
        (46, 34) ~ Dimension ~ b$setPreferredSize
        (unit ~ BorderFactory.createEmptyBorder) ~ b$setBorder
        false ~ b$setFocusable
        true ~ b$setRolloverEnabled
        action$tip ~ b$setToolTipText
        action$tip ~ b$getAccessibleContext$setAccessibleName
        ({ e |
            false ~ b$getModel$setRollover          // 窓が動いて、マウスが離れたことに気づけないため
            w ~ action$act
        } ~ Task) ~ b$addActionListener
        b
    }

    // 左の絵、題名、右のボタンの並んだ帯
    let captionBar: { w@Framed, name@JLabel, left@JComponent, actions@Seq<WindowAction> |
        let bar: (unit ~ BorderLayout) ~ JPanel<LayoutManager>
        w$colors$bar ~ bar$setBackground
        w$colors$ink ~ name$setForeground
        (name$getFont$getSize2D + 1.0 ~ toFloat) ~ name$getFont$deriveFont<Float> ~ name$setFont
        let buttons: (FlowLayout.RIGHT, 0, 0) ~ FlowLayout ~ JPanel<LayoutManager>
        false ~ buttons$setOpaque
        actions ~ for { a@WindowAction | (a, w) ~ windowButton ~ buttons$add<Component> }
        // 題名が窓の中央に来るように、左右の幅をそろえる
        buttons$getPreferredSize ~ left$setPreferredSize
        (left, BorderLayout.WEST) ~ bar$add
        (name, BorderLayout.CENTER) ~ bar$add
        (buttons, BorderLayout.EAST) ~ bar$add
        bar
    }
    // 窓のタイトルバー。題名は setTitle に合わせて変わる
    let titleBar@AppWindow -> JPanel: { w |
        let name: (w$getTitle, SwingConstants.CENTER) ~ JLabel<String, Int>
        let bar: (w, name, w ~ WindowIcon, #(WindowAction.Minimize, WindowAction.Maximize, WindowAction.Close)) ~ captionBar
        ("title", { e | w$getTitle ~ name$setText } ~ Task) ~ w$addPropertyChangeListener
        // 選ばれていない窓は、控えめな色にする
        ({ on@Bool |
            (on ~ if { w$theme$ink } { w$theme$muted }) ~ name$setForeground
            bar$repaint
        } ~ FocusWatch) ~ w$addWindowListener
        bar ~ w$dragBar
        bar
    }
    // 帯 bar を引くと、窓 w が動くようにする（最大化しない窓に使う）
    let dragWindow: { bar@Component, w@Window |
        var dx: 0
        var dy: 0
        (bar, { m@Mouse | m ~ match {
            Press[e] => { dx: e$getXOnScreen - w$getX; dy: e$getYOnScreen - w$getY; unit }
            Drag[e] => { (e$getXOnScreen - dx, e$getYOnScreen - dy) ~ w$setLocation<Int, Int>; unit }
            _ => unit
        } }) ~ onMouse
    }
    let FocusWatch: [f@Function] <- WindowAdapter[] {
        impl let windowActivated: { e, self | true ~ $f; unit }
        impl let windowDeactivated: { e, self | false ~ $f; unit }
    }
    // 窓のアイコンを決める。images は、大きさの違う同じ絵を小さい順に並べたもの
    let setIcons@Seq<BufferedImage> -> Window -> Unit: { images, w |
        let list: unit ~ java.util.ArrayList
        images ~ for { i | i ~ list$add; unit }
        list ~ w$setIconImages
        unit
    }
    // タイトルバーの左に、窓のアイコン（setIcons で決めたもの）を描く
    let WindowIcon: [window@JFrame] <- JComponent[] {
        impl let paintComponent: { g0, self |
            $window$getIconImages$isEmpty ~ if { unit } {
                let g@Graphics2D: g0$create
                (RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC) ~ g$setRenderingHint
                // 画面の拡大に合わせて、足りる大きさのうち、いちばん小さいものを使う
                let all: $window$getIconImages ~ collect
                let need: 18.0 * g$getTransform$getScaleX
                let img@Image: ({ i@Image | (self ~ i$getWidth) >= need } ~ all$find) ? (0 ~ $window$getIconImages$get)
                (img, 10, ($getHeight - 18) / 2, 18, 18, self) ~ g$drawImage
                g$dispose
            }
            unit
        }
    }

    // OS の枠がない窓を作る。閉じるときの動きは window と同じ
    //   ("題名", 中身, 1280, 800, Swing.dark, { true }) ~ Swing.appWindow
    let appWindow@String -> Component -> Int -> Int -> Theme -> _ -> AppWindow: { title, content, w, h, theme, canClose |
        let f: (title, theme, Maybe.Null ~ AtomicReference<_>) ~ AppWindow
        true ~ f$setUndecorated
        WindowConstants.DO_NOTHING_ON_CLOSE ~ f$setDefaultCloseOperation
        (canClose, f) ~ CloseGuard ~ f$addWindowListener
        let p: (f ~ titleBar, content) ~ framed
        theme$bar ~ p$setBackground
        p ~ f$setContentPane
        p ~ f$dragEdges
        (480, 320) ~ Dimension ~ f$setMinimumSize
        // 画面の中央に、はみ出さない大きさで出す
        let area: f$workArea
        let fw: (w, area$w) ~ java.lang.Math.min
        let fh: (h, area$h) ~ java.lang.Math.min
        (area$x + (area$w - fw) / 2, area$y + (area$h - fh) / 2, fw, fh) ~ Box ~ { b@Box | f ~ b$place }
        f$frameChanged
        f
    }

    // ---------- 確認と、ファイルを選ぶ画面 ----------

    // 塗りつぶしたボタン。primary は、いちばん目立たせるもの
    let FlatButton: [caption@String, primary@Bool, theme@Theme] <- JButton[caption] {
        impl let paintComponent: { g0, self |
            let g@Graphics2D: g0$create
            g ~ smooth
            let base: $primary ~ if { $theme$accent } { $theme$selection }
            (self$getModel$isRollover ~ if { base$brighter } { base }) ~ g$setColor
            (0, 0, $getWidth, $getHeight, 8, 8) ~ g$fillRoundRect
            self$isFocusOwner ~ if {
                $theme$ink ~ g$setColor
                (1, 1, $getWidth - 3, $getHeight - 3, 7, 7) ~ g$drawRoundRect
            }
            g$dispose
            g0 ~ super$paintComponent           // 文字
            unit
        }
    }
    let flatButton: { text@String, primary@Bool, theme@Theme, f |
        let b: (text, primary, theme) ~ FlatButton
        false ~ b$setContentAreaFilled
        false ~ b$setBorderPainted
        false ~ b$setFocusPainted
        false ~ b$setOpaque
        true ~ b$setRolloverEnabled
        (primary ~ if { theme$bar } { theme$ink }) ~ b$setForeground
        (96, 30) ~ Dimension ~ b$setPreferredSize
        (Cursor.HAND_CURSOR ~ Cursor.getPredefinedCursor) ~ b$setCursor
        (f ~ Task) ~ b$addActionListener
        b
    }

    let windowOf@Component -> Window: { c | (c, Window) ~ is ~ if { c } { c ~ SwingUtilities.getWindowAncestor } }

    // OS の枠がない、答えを待つ画面。ask は閉じるまで待ち、finish で渡した値を返す（取り消したら Maybe.Null）
    let AppDialog: [caption@String, theme@Theme, owner@Component, answer@AtomicReference] <- JDialog[owner ~ windowOf, caption, Dialog.ModalityType.APPLICATION_MODAL] {
        @Framed {
            impl let colors: { self | $theme }
            impl let active: { self | self$isActive }
            impl let close: { self | self$dispose; unit }
        }
        let finish: { v, self | (v ~ Maybe.Value) ~ $answer$set; self$dispose; unit }
        // body … 中身、buttons … 下に並べるボタン（primary のものは Enter でも押せる）、focus … はじめに入力する所
        let ask: { body@Component, buttons@Seq<FlatButton>, focus@Component, self |
            true ~ self$setUndecorated
            let foot: (FlowLayout.RIGHT, 8, 0) ~ FlowLayout ~ JPanel<LayoutManager>
            false ~ foot$setOpaque
            ((12, 0, 10, 4) ~ BorderFactory.createEmptyBorder) ~ foot$setBorder
            buttons ~ for { b@FlatButton |
                b ~ foot$add<Component>
                ("ENTER", { e | b$doClick }, b) ~ bindKey       // 選んでいるボタンを、primary より先に
                b$primary ~ if { b ~ self$getRootPane$setDefaultButton }
            }
            let name: ($caption, SwingConstants.CENTER) ~ JLabel<String, Int>
            let bar: (self, name, unit ~ JLabel, #(WindowAction.Close)) ~ captionBar
            (bar, self) ~ dragWindow
            let p: (bar, body) ~ framed
            $theme$bar ~ p$setBackground
            (foot, BorderLayout.SOUTH) ~ p$add
            (p, $theme) ~ outline
            p ~ self$setContentPane
            ("ESCAPE", { e | self$dispose }, self$getRootPane) ~ bindKey
            self$pack
            $owner ~ self$setLocationRelativeTo
            focus$requestFocusInWindow
            true ~ self$setVisible
            $answer$get
        }
    }
    let dialog@String -> Theme -> Component -> AppDialog: { title, theme, owner |
        (title, theme, owner, Maybe.Null ~ AtomicReference<_>) ~ AppDialog
    }

    // フォルダーとファイルの小さな絵
    let FileIcon: [folder@Bool, color@Color] {
        @Icon {
            impl let getIconWidth: { self | 18 }
            impl let getIconHeight: { self | 16 }
            impl let paintIcon: { c, g0, x, y, self |
                let g@Graphics2D: g0$create
                g ~ smooth
                $color ~ g$setColor
                $folder ~ if {
                    (x + 1, y + 2, 7, 5, 2, 2) ~ g$fillRoundRect
                    (x + 1, y + 4, 15, 10, 3, 3) ~ g$fillRoundRect
                } { (x + 3, y + 1, 10, 13, 2, 2) ~ g$drawRoundRect }
                g$dispose
                unit
            }
        }
    }
    let FileCell: [theme@Theme] <- JLabel[] {
        @ListCellRenderer {
            impl let getListCellRendererComponent: { list, value, index, selected, focused, self |
                let f@java.io.File: value
                let folder: f$isDirectory
                f$getName ~ self$setText
                ((folder, folder ~ if { $theme$accent } { $theme$muted }) ~ FileIcon) ~ self$setIcon
                true ~ self$setOpaque
                (selected ~ if { $theme$selection } { $theme$surface }) ~ self$setBackground
                $theme$ink ~ self$setForeground
                ((0, 8, 0, 8) ~ BorderFactory.createEmptyBorder) ~ self$setBorder
                self
            }
        }
    }
    // フォルダー dir の中の、フォルダーと、拡張子が ext（"png,jpg" のように書く）のファイル。隠れているものは除く
    let filesIn@java.io.File -> String -> Seq<java.io.File>: { dir, ext |
        let all: dir$listFiles                  // 読めないフォルダーでは unit になる
        let ends: "," ~ ext$split<String>
        (all, Seq) ~ is ~ if {
            let shown: { f@java.io.File |
                let n: f$getName$toLowerCase
                (f$isHidden ~ not) && (f$isDirectory || ({ x@String | ("." + x) ~ n$endsWith } ~ ends$any))
            } ~ all$filter ~ collect
            { f@java.io.File | (f$isDirectory ~ if { "0" } { "1" }) + f$getName$toLowerCase } ~ shown$sortBy
        } { seq }
    }
    // 名前に拡張子がなければ、ext の先頭のものを付ける
    let withExt@String -> String -> String: { name, ext |
        "." ~ name$contains ~ if { name } { name + "." + (("," ~ ext$split<String>)#0) }
    }

    // 配色に合わせた、確認とファイル選択の画面。owner の窓の中央に出す
    //   let d: (Swing.dark, window) ~ Swing.dialogs
    //   ("変更を捨てますか？", "捨てる") ~ d$confirm        // Bool
    //   ("Cake のソース", "cake") ~ d$chooseOpen            // String?（取り消したら Maybe.Null）
    let Dialogs: [theme@Theme, owner@Component, folder@AtomicReference] {
        let message@String -> Self -> JTextArea: { text, self |
            let a: text ~ JTextArea<String>
            a ~ $theme$text
            $theme$bar ~ a$setBackground
            false ~ a$setEditable
            false ~ a$setFocusable
            ("Label.font" ~ UIManager.getFont<_>) ~ a$setFont
            ((18, 22, 10, 22) ~ BorderFactory.createEmptyBorder) ~ a$setBorder
            a
        }
        // yes は、進めるほうのボタンの文字。はじめは取り消すほうを選んでおく
        let confirm@String -> String -> Self -> Bool: { text, yes, self |
            let d: ("確認", $theme, $owner) ~ dialog
            let no: ("キャンセル", false, $theme, { e | d$dispose }) ~ flatButton
            let ok: (yes, true, $theme, { e | true ~ d$finish }) ~ flatButton
            ((text ~ self$message, #(ok, no), no) ~ d$ask) != Maybe.Null
        }
        let alert@String -> Self -> Unit: { text, self |
            let d: ("エラー", $theme, $owner) ~ dialog
            let ok: ("OK", true, $theme, { e | d$dispose }) ~ flatButton
            (text ~ self$message, #(ok), ok) ~ d$ask
            unit
        }

        // what は選ぶものの名前、ext は拡張子（いくつもあれば "png,jpg" のように書く）
        let chooseOpen@String -> String -> Self -> String?: { what, ext, self | (false, what, ext) ~ self$choose }
        // 拡張子がなければ付け、すでにあるファイルなら上書きしてよいか尋ねる
        let chooseSave@String -> String -> Self -> String?: { what, ext, self | (true, what, ext) ~ self$choose }

        let choose@Bool -> String -> String -> Self -> String?: { save, what, ext, self |
            let verb: save ~ if { "保存" } { "開く" }
            let d: (what + "を" + verb, $theme, $owner) ~ dialog
            var dir@java.io.File: $folder$get
            let model: unit ~ DefaultListModel
            let list: unit ~ JList
            let place: "" ~ JLabel<String>
            let note: " " ~ JLabel<String>
            let name: 30 ~ JTextField<Int>

            let show@java.io.File -> Unit: { f |
                dir: f
                f$getPath ~ place$setText
                " " ~ note$setText
                model$clear
                (f, ext) ~ filesIn ~ for { x | x ~ model$addElement }
                unit
            }
            let up: { e | let p: dir$getParentFile; (p, java.io.File) ~ is ~ if { p ~ show } }
            let done@java.io.File -> Unit: { f |
                f$getParentFile ~ $folder$set
                f$getPath ~ d$finish
            }
            // 書いてある名前（パスでもよい）に決める
            let accept: { u |
                let t: name$getText$trim
                let at: { s@String | let f: s ~ java.io.File<String>; (f$isAbsolute ~ if { f } { (dir, s) ~ java.io.File<java.io.File, String> })$getCanonicalFile$get }
                let f@java.io.File: t ~ at
                let g@java.io.File: (t, ext) ~ withExt ~ at
                t$isEmpty ~ if { unit } {
                    f$isDirectory ~ if { "" ~ name$setText; f ~ show } {
                        save ~ if {
                            g$getParentFile$isDirectory ~ if {
                                let dialogs: ($theme, d, $folder) ~ Self
                                (g$exists ~ not) || ((g$getName + " を上書きしますか？", "上書き") ~ dialogs$confirm) ~ if { g ~ done }
                            } { "フォルダーがありません" ~ note$setText }
                        } {
                            f$isFile ~ if { f ~ done } { g$isFile ~ if { g ~ done } { "ファイルがありません: " + t ~ note$setText } }
                        }
                    }
                }
                unit
            }
            // 一覧で選んでいるフォルダーに入る。ファイルなら、それに決める
            let enter: { u |
                let s: list$getSelectedValue
                ((s, java.io.File) ~ is) && (name$getText$isEmpty || list$isFocusOwner) ~ if {
                    s$isDirectory ~ if { s ~ show } { unit ~ accept }
                } { unit ~ accept }
                unit
            }

            model ~ list$setModel
            $theme ~ FileCell ~ list$setCellRenderer
            ListSelectionModel.SINGLE_SELECTION ~ list$setSelectionMode
            26 ~ list$setFixedCellHeight
            $theme$surface ~ list$setBackground
            ({ e |
                let s: list$getSelectedValue
                (s, java.io.File) ~ is ~ if {
                    s$isDirectory ~ if { save ~ if { unit } { "" ~ name$setText } } { s$getName ~ name$setText }
                }
            } ~ Task) ~ list$addListSelectionListener
            (list, { m@Mouse | m ~ match {
                Press[e] => { e$getClickCount = 2 ~ if { unit ~ enter }; unit }
                _ => unit
            } }) ~ onMouse
            ("ENTER", { e | unit ~ enter }, list) ~ bindKey
            ("BACK_SPACE", up, list) ~ bindKey

            // 上に、よく使う場所とドライブ
            let home: unit ~ javax.swing.filechooser.FileSystemView.getFileSystemView
            let jump: { text@String, f@java.io.File | ((text, { e | f ~ show }) ~ button) ~ $theme$button }
            let places: unit ~ Builder
            (("↑ 上へ", up) ~ button ~ $theme$button) ~ places$add
            ("デスクトップ", home$getHomeDirectory) ~ jump ~ places$add
            ("ドキュメント", home$getDefaultDirectory) ~ jump ~ places$add
            (unit ~ java.io.File.listRoots) ~ for { r@java.io.File | (r$getPath, r) ~ jump ~ places$add; unit }
            place ~ $theme$label
            ((0, 10, 6, 10) ~ BorderFactory.createEmptyBorder) ~ place$setBorder
            let head: (places$build ~ bar ~ $theme$toolbar, place) ~ framed
            false ~ head$setOpaque

            // 下に、名前の欄
            name ~ $theme$text
            ($theme$muted ~ BorderFactory.createLineBorder<Color>, (5, 8, 5, 8) ~ BorderFactory.createEmptyBorder) ~ BorderFactory.createCompoundBorder ~ name$setBorder
            note ~ $theme$label
            let foot: (note, name) ~ framed
            false ~ foot$setOpaque
            ((4, 10, 0, 10) ~ BorderFactory.createEmptyBorder) ~ foot$setBorder

            let body: (head, (list ~ scroll) ~ $theme$scroll) ~ framed
            (foot, BorderLayout.SOUTH) ~ body$add
            false ~ body$setOpaque
            (640, 420) ~ Dimension ~ body$setPreferredSize
            dir ~ show
            let ok: (verb, true, $theme, { e | unit ~ enter }) ~ flatButton
            let no: ("キャンセル", false, $theme, { e | d$dispose }) ~ flatButton
            (body, #(ok, no), save ~ if { name } { list }) ~ d$ask
        }
    }
    let dialogs@Theme -> Component -> Dialogs: { theme, owner |
        (theme, owner, (("." ~ java.io.File<String>)$getCanonicalFile$get) ~ AtomicReference<_>) ~ Dialogs
    }
}
