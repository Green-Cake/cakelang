// 小さな 2D ゲームのためのライブラリ
//
//   場面（Scene）を作り、Game.run に渡すと、窓を開いて動かす。
//   場面は書き換えず、update で「次の場面」を返す。別の型の場面を返せば、画面が切り替わる。
//
//     use `game`
//     use java.awt.Color
//     let Hello: [x@Double] {
//         @Game.Scene {
//             impl let update@Game.Input -> Self -> Game.Scene: { i, self | ($x + (("LEFT", "RIGHT") ~ i$axis) * 300.0 * i$dt) ~ Hello }
//             impl let draw@Game.Canvas -> Self -> Unit: { c, self |
//                 Color.BLACK ~ c$clear
//                 (($x, 100.0) ~ Game.V2, 20.0, Color.WHITE) ~ c$circle
//             }
//         }
//     }
//     (100.0 ~ Hello, "題名", 640, 360) ~ Game.run
//
//   窓がなくても、Game.advance で場面を進め、Game.render で絵にできる（テストに使う）。
use `swing`
use java.awt.*
use java.awt.event.*
use java.awt.image.BufferedImage
use java.util.concurrent.atomic.AtomicReference
use javax.sound.sampled.*
use javax.swing.JPanel
use javax.swing.KeyStroke

namespace Game {

    // ---------- 計算 ----------

    let clamp@Double -> Double -> Double -> Double: { v, low, high | (low, (v, high) ~ java.lang.Math.min) ~ java.lang.Math.max }

    // 位置や速さ。+ - と、数との * / が使える
    let V2: [x@Double, y@Double] {
        @Add { impl let add: { o, self | ($x + o$x, $y + o$y) ~ Self } }
        @Sub { impl let sub: { o, self | ($x - o$x, $y - o$y) ~ Self } }
        @Neg { impl let neg: { self | (-$x, -$y) ~ Self } }
        @Scale { impl let scale: { k, self | ($x * k, $y * k) ~ Self } }
        let length@Self -> Double: { self | ($x * $x + $y * $y) ~ java.lang.Math.sqrt }
    }
    // 角度（度。0 が右、90 が下）と長さから作る
    let polar@Double -> Double -> V2: { degrees, length |
        let a: degrees ~ java.lang.Math.toRadians
        ((a ~ java.lang.Math.cos) * length, (a ~ java.lang.Math.sin) * length) ~ V2
    }

    // 四角。(x, y) は左上
    let Rect: [x@Double, y@Double, w@Double, h@Double] {
        let right@Self -> Double: { self | $x + $w }
        let bottom@Self -> Double: { self | $y + $h }
        let center@Self -> V2: { self | ($x + $w / 2.0, $y + $h / 2.0) ~ V2 }
        let move@V2 -> Self -> Self: { d, self | ($x + d$x, $y + d$y, $w, $h) ~ Self }
        // 重なっているか（辺が触れているだけなら false）
        let overlaps@Rect -> Self -> Bool: { o, self | $x < o$right && o$x < self$right && $y < o$bottom && o$y < self$bottom }
        let contains@V2 -> Self -> Bool: { p, self | p$x >= $x && p$x < self$right && p$y >= $y && p$y < self$bottom }
    }
    let centered@V2 -> Double -> Double -> Rect: { c, w, h | (c$x - w / 2.0, c$y - h / 2.0, w, h) ~ Rect }

    // 乱数。同じ種からは、いつも同じ値になる。次の値がほしいときは next を使う
    let Dice: [seed@Long] {
        let value@Self -> Double: { self | ($seed ~ java.util.SplittableRandom<Long>)$nextDouble<> }      // 0 以上 1 未満
        let between@Double -> Double -> Self -> Double: { low, high, self | low + self$value * (high - low) }
        let next@Self -> Self: { self | ($seed + 1L) ~ Self }
    }
    let dice@Unit -> Dice: { u | (unit ~ java.lang.System.nanoTime) ~ Dice }

    // ---------- 入力 ----------

    // 1 コマ分の入力。キーの名前は "UP"、"SPACE"、"ENTER"、"W" など（KeyEvent の VK_ の後ろ）。
    // held は押している間、pressed は押した瞬間の 1 コマだけ入る。
    // 窓がほかの窓の後ろに回ると、pressed に "BLUR" が入る（一時停止に使う）
    let noKeys@Seq<String>: #()
    let Input: [held@Seq<String>, pressed@Seq<String>, dt@Double] {
        let down@String -> Self -> Bool: { key, self | key ~ $held$contains }
        let hit@String -> Self -> Bool: { key, self | key ~ $pressed$contains }
        // 2 つのキーを -1、0、1 にする
        let axis@String -> String -> Self -> Double: { minus, plus, self |
            (plus ~ self$down ~ if { 1.0 } { 0.0 }) - (minus ~ self$down ~ if { 1.0 } { 0.0 })
        }
    }
    let step: 1.0 / 120.0                               // 1 コマの秒数。描く回数とは関係なく、いつも同じ
    let idle: (noKeys, noKeys, step) ~ Input     // 何も押していない

    // ---------- 音 ----------

    // 高さ from から to へ変わりながら、だんだん小さくなる音
    let Tone: [from@Double, to@Double, millis@Int, volume@Double] {
        let samples@Self -> Int: { self | $millis * rate / 1000 }
        // 8 ビットの波形
        let wave@Self -> _: { self |
            let out: unit ~ java.io.ByteArrayOutputStream
            let n: self$samples
            var phase@Double: 0.0
            0..<n ~ for { i@Int |
                let t: i * 1.0 / n
                phase: phase + ($from + ($to - $from) * t) / rate
                // 角ばった波のほうが、昔のゲームらしい音になる
                let s: (phase - (phase ~ java.lang.Math.floor)) < 0.5 ~ if { 1.0 } { -1.0 }
                (s * 100.0 * $volume * (1.0 - t)) ~ toInt ~ out$write<Int>
            }
            out$toByteArray
        }
    }
    let rate: 22050
    let tone@Double -> Int -> Tone: { pitch, millis | (pitch, pitch, millis, 0.25) ~ Tone }

    let load@Tone -> Clip: { t |
        let c: unit ~ AudioSystem.getClip<>
        ((rate ~ toFloat, 8, 1, true, false) ~ AudioFormat, t$wave, 0, t$samples) ~ c$open
        c
    }
    let replay@Clip -> Unit: { c |
        c$stop
        0 ~ c$setFramePosition
        c$start
        unit
    }
    // 音を鳴らす係。画面が止まらないように、別のスレッドで鳴らす。音の出ない環境では何もしない
    let Speaker: [clips@java.util.HashMap, worker@java.util.concurrent.ExecutorService] {
        let play@Tone -> Self -> Unit: { t, self |
            ({ (t ~ self$clip) ~ replay } ~ Swing.Task) ~ $worker$submit<java.lang.Runnable>
            unit
        }
        // 一度作った音は、とっておいて使い回す
        let clip@Tone -> Self -> Clip: { t, self |
            t ~ $clips$containsKey ~ if { unit } { (t, t ~ load) ~ $clips$put; unit }
            let c@Clip: t ~ $clips$get
            c
        }
    }
    let speaker@Unit -> Speaker: { u |
        (unit ~ java.util.HashMap, unit ~ java.util.concurrent.Executors.newSingleThreadExecutor<>) ~ Speaker
    }

    // ---------- 描画 ----------

    // 描く相手。大きさは窓に関係なく、いつも Game.run で決めた w x h
    let Canvas: [g@Graphics2D, w@Double, h@Double] {
        let area@Self -> Rect: { self | (0.0, 0.0, $w, $h) ~ Rect }
        let center@Self -> V2: { self | self$area$center }
        let clear@Color -> Self -> Unit: { color, self | (self$area, color) ~ self$rect }
        let rect@Rect -> Color -> Self -> Unit: { r, color, self | (r, 0.0, color) ~ self$round }
        // 角の丸い四角
        let round@Rect -> Double -> Color -> Self -> Unit: { r, radius, color, self |
            color ~ $g$setColor
            ((r$x, r$y, r$w, r$h, radius * 2.0, radius * 2.0) ~ java.awt.geom.RoundRectangle2D.Double) ~ $g$fill
            unit
        }
        let circle@V2 -> Double -> Color -> Self -> Unit: { p, radius, color, self |
            color ~ $g$setColor
            ((p$x - radius, p$y - radius, radius * 2.0, radius * 2.0) ~ java.awt.geom.Ellipse2D.Double) ~ $g$fill
            unit
        }
        let line@V2 -> V2 -> Double -> Color -> Self -> Unit: { a, b, width, color, self |
            color ~ $g$setColor
            ((width ~ toFloat, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND) ~ BasicStroke) ~ $g$setStroke
            ((a$x, a$y, b$x, b$y) ~ java.awt.geom.Line2D.Double) ~ $g$draw
            unit
        }
        // p を中心にして文字を書く
        let text@String -> V2 -> Int -> Color -> Self -> Unit: { s, p, size, color, self |
            color ~ $g$setColor
            ((Font.SANS_SERIF, Font.BOLD, size) ~ Font) ~ $g$setFont
            let m: $g$getFontMetrics<>
            let x: p$x - (s ~ m$stringWidth<String>) / 2.0
            let y: p$y + (m$getAscent - m$getDescent) / 2.0
            (s, x ~ toFloat, y ~ toFloat) ~ $g$drawString<String, Float, Float>
            unit
        }
    }
    // 色を薄くする。a は 0（見えない）から 1 まで
    let fade@Color -> Double -> Color: { c, a | (c$getRed, c$getGreen, c$getBlue, ((a, 0.0, 1.0) ~ clamp) * 255.0 ~ toInt) ~ Color }

    // ---------- 火花 ----------

    // 飛び散って消える粒。left は残りの秒数、life ははじめの秒数
    let Spark: [at@V2, speed@V2, left@Double, life@Double, color@Color] {
        let update@Double -> Self -> Self: { dt, self | ($at + $speed * dt, $speed * (1.0 - 2.5 * dt), $left - dt, $life, $color) ~ Self }
        let draw@Canvas -> Self -> Unit: { c, self | ($at, 3.0, ($color, $left / $life) ~ fade) ~ c$circle }
    }
    let noSparks@Seq<Spark>: #()
    let noTrail@Seq<V2>: #()
    // at から n 個の粒を散らす
    let burst@V2 -> Int -> Color -> Dice -> Seq<Spark>: { at, n, color, dice |
        { i@Int |
            let d: (dice$seed * 1000L + (i ~ toLong)) ~ Dice
            let life: (0.25, 0.7) ~ d$next$between
            (at, (d$value * 360.0, (40.0, 320.0) ~ d$next$next$between) ~ polar, life, life, color) ~ Spark
        } ~ (0..<n)$map ~ collect
    }
    // 粒を進めて、消えたものを除く
    let spread@Seq<Spark> -> Double -> Seq<Spark>: { sparks, dt |
        ({ s | s$left > 0.0 } ~ ({ s | dt ~ s$update } ~ sparks$map)$filter) ~ collect
    }

    // ---------- 場面 ----------

    let silence@Seq<Tone>: #()
    let Scene: trait {
        let update@Input -> Self -> Scene                    // 1 コマ進めた、次の場面
        let draw@Canvas -> Self -> Unit
        let sounds@Self -> Seq<Tone>: { self | silence }         // この場面になったときに鳴らす音
    }

    // 同じ入力で n コマ進める。押した瞬間のキーは、はじめの 1 コマだけに渡す
    let advance@Scene -> Input -> Int -> Scene: { scene, input, n |
        var s@Scene: scene
        0..<n ~ for { i@Int | s: (i = 0 ~ if { input } { (input$held, noKeys, input$dt) ~ Input }) ~ s$update }
        s
    }
    let paint@Scene -> Graphics2D -> Int -> Int -> Unit: { scene, g, w, h |
        g ~ Swing.smooth
        (RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE) ~ g$setRenderingHint
        ((g, w ~ toDouble, h ~ toDouble) ~ Canvas) ~ scene$draw
    }
    // 場面を画像にする
    let render@Scene -> Int -> Int -> BufferedImage: { scene, w, h |
        let img: (w, h, BufferedImage.TYPE_INT_RGB) ~ BufferedImage
        let g: img$createGraphics
        (scene, g, w, h) ~ paint
        g$dispose
        img
    }

    // ---------- 窓 ----------

    // 場面を動かして見せる部品。どの関数も、画面のスレッドで呼ぶ。
    // time は、最後に進めた時刻（ナノ秒）と、まだ進めていない残りの秒数
    let Time: [last@Long, rest@Double]
    let Stage: [w@Int, h@Int, now@AtomicReference, time@AtomicReference, held@java.util.LinkedHashSet, pressed@java.util.LinkedHashSet, speaker@Speaker, muted@AtomicReference] <- JPanel[] {
        let scene@Self -> Scene: { self | let s@Scene: $now$get; s }
        let clock@Self -> Time: { self | let t@Time: $time$get; t }
        let quiet@Self -> Bool: { self | let q@Bool: $muted$get; q }

        let press@String -> Self -> Unit: { key, self |
            // 押し続けると同じキーが何度も来るので、はじめの 1 回だけを使う
            (key ~ $held$add) ~ if { key ~ $pressed$add; unit }
            unit
        }
        let release@String -> Self -> Unit: { key, self | key ~ $held$remove; unit }
        let blur@Self -> Unit: { self |
            $held$clear
            "BLUR" ~ $pressed$add
            unit
        }

        // 今の時刻 t まで進めて、描き直す
        let frame@Long -> Self -> Unit: { t, self |
            let c: self$clock
            // 長く止まったあとに、まとめて進みすぎないようにする
            let due: c$rest + (((t - c$last) / 1000000000.0, 0.0, 0.1) ~ clamp)
            let n: (due / step) ~ toInt
            ((t, due - n * step) ~ Time) ~ $time$set
            0..<n ~ for { i@Int | self$tick }
            self$paintNow
        }
        let tick@Self -> Unit: { self |
            let input: (self$heldKeys, self$pressedKeys, step) ~ Input
            $pressed$clear
            "M" ~ input$hit ~ if { (self$quiet ~ not) ~ $muted$set }
            let next: input ~ self$scene$update
            next ~ $now$set
            self$quiet ~ if { unit } { next$sounds ~ for { s@Tone | s ~ $speaker$play } }
            unit
        }
        let heldKeys@Self -> Seq<String>: { self | { k | k ~ str } ~ ($held ~ collect)$map ~ collect }
        let pressedKeys@Self -> Seq<String>: { self | { k | k ~ str } ~ ($pressed ~ collect)$map ~ collect }
        let paintNow@Self -> Unit: { self |
            (0, 0, $getWidth, $getHeight) ~ $paintImmediately<Int, Int, Int, Int>
            (unit ~ Toolkit.getDefaultToolkit)$sync
            unit
        }

        // 縦横の比を保って、窓いっぱいに広げる。余った所は黒
        impl let paintComponent: { g0, self |
            let g@Graphics2D: g0$create
            Color.BLACK ~ g$setColor
            (0, 0, $getWidth, $getHeight) ~ g$fillRect
            let k: ($getWidth * 1.0 / $w, $getHeight * 1.0 / $h) ~ java.lang.Math.min
            (($getWidth - $w * k) / 2.0, ($getHeight - $h * k) / 2.0) ~ g$translate<Double, Double>
            (k, k) ~ g$scale
            (0, 0, $w, $h) ~ g$clipRect
            (self$scene, g, $w, $h) ~ paint
            g$dispose
            unit
        }
    }
    // "pressed UP" や "ctrl released A" の最後の語
    let keyName@KeyEvent -> String: { e | (" " ~ split) ~ { f | ((e ~ KeyStroke.getKeyStrokeForEvent) ~ str) ~ f } ~ { xs@Seq<String> | xs$last ? "" } }
    let Keys: [stage@Stage] <- KeyAdapter[] {
        impl let keyPressed: { e, self | (e ~ keyName) ~ $stage$press }
        impl let keyReleased: { e, self | (e ~ keyName) ~ $stage$release }
    }
    let stage@Scene -> Int -> Int -> Stage: { scene, w, h |
        let s: (w, h, scene ~ AtomicReference<_>, ((unit ~ java.lang.System.nanoTime, 0.0) ~ Time) ~ AtomicReference<_>,
            unit ~ java.util.LinkedHashSet<>, unit ~ java.util.LinkedHashSet<>, unit ~ speaker, false ~ AtomicReference<_>) ~ Stage
        (w, h) ~ Dimension ~ s$setPreferredSize
        true ~ s$setFocusable
        // 日本語入力がオンでも、文字のキーをそのまま受け取る
        false ~ s$enableInputMethods
        s ~ Keys ~ s$addKeyListener
        s
    }
    let Focus: [stage@Stage] <- WindowAdapter[] {
        impl let windowLostFocus: { e, self | $stage$blur }
        impl let windowGainedFocus: { e, self | $stage$requestFocusInWindow; unit }
    }

    // 画面の書き換えに合わせた間隔で frame を呼び続ける
    let Pump: [stage@Stage, gap@Long] {
        @java.lang.Runnable { impl let run: { self |
            var next@Long: unit ~ java.lang.System.nanoTime
            loop {
                ({ (unit ~ java.lang.System.nanoTime) ~ $stage$frame } ~ Swing.Task) ~ EventQueue.invokeAndWait
                next: (next + $gap, unit ~ java.lang.System.nanoTime) ~ java.lang.Math.max<Long, Long>
                let wait: next - (unit ~ java.lang.System.nanoTime)
                wait > 0L ~ if { wait ~ java.util.concurrent.TimeUnit.NANOSECONDS$sleep }
                true
            }
            unit
        } }
    }

    // 窓を開いて、場面を動かす。w x h はゲームの中の大きさで、窓の大きさを変えると一緒に伸び縮みする。
    // M キーで音を消せる
    let run@Scene -> String -> Int -> Int -> Unit: { scene, title, w, h |
        ({
            let s: (scene, w, h) ~ stage
            // 窓の縁とタイトルバーの分を足して、中身がちょうど w x h になるようにする
            let f: (title, s, w + 10, h + 44, Swing.dark, { true }) ~ Swing.appWindow
            s ~ Focus ~ f$addWindowFocusListener
            true ~ f$setVisible
            s$requestFocusInWindow
            let rate: f$getGraphicsConfiguration$getDevice$getDisplayMode$getRefreshRate
            let fps: rate < 30 ~ if { 60 } { rate }               // 分からないときは 0 が返る
            let t: ((s, 1000000000L / fps) ~ Pump) ~ java.lang.Thread<java.lang.Runnable>
            true ~ t$setDaemon
            t$start
            unit
        }) ~ Swing.later
        unit
    }
}
