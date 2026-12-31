// Cake Studio のアイコン: ひと切れを切り出したケーキ。切り出したほうにだけ、いちごがのる。
// 1 色の線で描く。小さいときは線がつぶれるので、ひと切れだけの形を使う。
use `swing`
use java.awt.*
use java.awt.geom.Arc2D
use java.awt.geom.Path2D
use java.awt.image.BufferedImage

namespace CakeIcon {
    let flat: 0.58                      // 斜めから見た円の、縦のつぶれ具合

    // 斜めから見た円柱の、角度 from から to まで。(x, y) は上の面の中心で、90 度が手前。from は 0 以下、to は 90 以下
    let Disc: [x@Double, y@Double, r@Double, h@Double, from@Double, to@Double] {
        let px@Double -> Self -> Double: { t, self | $x + $r * (t ~ java.lang.Math.toRadians ~ java.lang.Math.cos) }
        let py@Double -> Self -> Double: { t, self | $y + $r * flat * (t ~ java.lang.Math.toRadians ~ java.lang.Math.sin) }
        // 角度 a から b までの弧。down だけ下げる
        let arc@Double -> Double -> Double -> Self -> Shape: { a, b, down, self |
            ($x - $r, $y - $r * flat + down, 2.0 * $r, 2.0 * $r * flat, -a, a - b, Arc2D.OPEN) ~ Arc2D.Double
        }

        // ひと切れを取ったあとのケーキ
        let cake@Graphics2D -> Self -> Unit: { g, self |
            // 奥の切り口。手前の壁に隠れる所は、あとで消す
            let back: unit ~ Path2D.Double
            ($x, $y + $h) ~ back$moveTo<Double, Double>
            ($from ~ self$px, ($from ~ self$py) + $h) ~ back$lineTo<Double, Double>
            ($from ~ self$px, $from ~ self$py) ~ back$lineTo<Double, Double>
            back ~ g$draw

            let hidden: unit ~ Path2D.Double
            ($x, $y) ~ hidden$moveTo<Double, Double>
            ($to ~ self$px, $to ~ self$py) ~ hidden$lineTo<Double, Double>
            ($to ~ self$px, ($to ~ self$py) + $h) ~ hidden$lineTo<Double, Double>
            ($x - 3.0, $y + $h) ~ hidden$lineTo<Double, Double>
            hidden$closePath
            let wall: ($to, 180.0, 0.0) ~ self$arc ~ Path2D.Double<Shape>
            ((180.0, $to, $h) ~ self$arc, true) ~ wall$append<Shape, Bool>
            wall$closePath
            (g, { e@Graphics2D | hidden ~ e$fill; wall ~ e$fill }) ~ erase
            wall ~ g$draw

            // 上の面
            let top: ($to, $from + 360.0, 0.0) ~ self$arc ~ Path2D.Double<Shape>
            ($x, $y) ~ top$lineTo<Double, Double>
            top$closePath
            top ~ g$draw
            unit
        }

        // 切り出したひと切れ。まわりを gap だけ空けて、後ろの線を消す
        let piece@Graphics2D -> Double -> Self -> Unit: { g, gap, self |
            let edge: unit ~ Path2D.Double
            ($x, $y) ~ edge$moveTo<Double, Double>
            (($from, 0.0, 0.0) ~ self$arc, true) ~ edge$append<Shape, Bool>
            ((0.0, $to, $h) ~ self$arc, true) ~ edge$append<Shape, Bool>
            ($x, $y + $h) ~ edge$lineTo<Double, Double>
            edge$closePath
            (g, edge, gap) ~ clear
            edge ~ g$draw
            ($from, $to, 0.0) ~ self$arc ~ g$draw
            let cut: unit ~ Path2D.Double
            ($x, $y) ~ cut$moveTo<Double, Double>
            ($to ~ self$px, $to ~ self$py) ~ cut$lineTo<Double, Double>
            ($to ~ self$px, ($to ~ self$py) + $h) ~ cut$lineTo<Double, Double>
            cut ~ g$draw
            unit
        }
    }

    // f で描いた所を、透明に戻す
    let erase: { g@Graphics2D, f |
        let c: g$getComposite
        AlphaComposite.DstOut ~ g$setComposite
        g ~ f
        c ~ g$setComposite
        unit
    }
    // 形 s と、そのまわりの線の幅 gap を透明に戻す
    let clear: { g@Graphics2D, s@Shape, gap@Double |
        (g, { e@Graphics2D |
            let old: e$getStroke
            s ~ e$fill
            gap ~ pen ~ e$setStroke
            s ~ e$draw
            old ~ e$setStroke
        }) ~ erase
    }
    let pen: { w@Double | (w ~ toFloat, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND) ~ BasicStroke }

    // 先が上を向いたいちご。(x, y) は底の中央
    let berry: { g@Graphics2D, x@Double, y@Double, w@Double, h@Double, gap@Double |
        let p: unit ~ Path2D.Double
        (x, y - h) ~ p$moveTo<Double, Double>
        (x - w * 0.28, y - h, x - w * 0.62, y - h * 0.45, x - w * 0.5, y - h * 0.16) ~ p$curveTo<Double, Double, Double, Double, Double, Double>
        (x - w * 0.42, y + h * 0.05, x + w * 0.42, y + h * 0.05, x + w * 0.5, y - h * 0.16) ~ p$curveTo<Double, Double, Double, Double, Double, Double>
        (x + w * 0.62, y - h * 0.45, x + w * 0.28, y - h, x, y - h) ~ p$curveTo<Double, Double, Double, Double, Double, Double>
        (g, p, gap) ~ clear
        p ~ g$fill
        unit
    }

    // どちらも 64 x 64 の中に描く
    let whole: { g@Graphics2D |
        3.2 ~ pen ~ g$setStroke
        g ~ ((23.0, 19.0, 21.0, 15.0, -12.0, 52.0) ~ Disc)$cake
        (g, 7.4) ~ ((35.0, 31.5, 26.0, 14.0, -12.0, 52.0) ~ Disc)$piece
        (g, 50.5, 36.7, 9.5, 12.0, 4.0) ~ berry
    }
    let slice: { g@Graphics2D |
        4.6 ~ pen ~ g$setStroke
        (g, 4.6) ~ ((6.0, 23.0, 49.0, 17.0, -14.0, 48.0) ~ Disc)$piece
        (g, 34.5, 31.0, 15.0, 22.0, 8.0) ~ berry
    }

    // 1 辺 size の画像。明るい所に置いても見えるように、角の丸い地を敷く
    let image@Int -> Bool -> Swing.Theme -> BufferedImage: { size, small, theme |
        let blank: { u | (size, size, BufferedImage.TYPE_INT_ARGB) ~ BufferedImage }
        let ready: { img@BufferedImage |
            let g: img$createGraphics
            g ~ Swing.smooth
            (RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE) ~ g$setRenderingHint
            g
        }
        // 線は、消しても地に穴があかないように、別の画像に描いてから重ねる
        let lines: unit ~ blank
        let pen: lines ~ ready
        let k: size / 64.0 * (small ~ if { 0.92 } { 0.80 })
        let margin: (size - 64.0 * k) / 2.0
        (margin, margin) ~ pen$translate<Double, Double>
        (k, k) ~ pen$scale
        theme$ink ~ pen$setColor
        small ~ if { pen ~ slice } { pen ~ whole }
        pen$dispose

        let img: unit ~ blank
        let g: img ~ ready
        theme$bar ~ g$setColor
        let round: small ~ if { size / 6 } { size * 3 / 8 }
        (0, 0, size, size, round, round) ~ g$fillRoundRect
        (lines, 0, 0, unit ~ javax.swing.JPanel) ~ g$drawImage<Image, Int, Int, java.awt.image.ImageObserver>
        g$dispose
        img
    }

    // 窓に渡すもの。小さい順（タイトルバーは 18 で、画面の拡大に合わせて 36 まで使う）
    let images@Swing.Theme -> Seq<BufferedImage>: { theme |
        let small: #(16, 18, 20, 24, 28, 32, 36)$map { s | (s, true, theme) ~ image }
        let large: #(48, 64, 128, 256)$map { s | (s, false, theme) ~ image }
        large ~ small$concat
    }
}
