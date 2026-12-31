// game ライブラリ: 計算、入力、音、場面、画面の部品
use `game`
use java.awt.Color
use java.awt.event.KeyEvent
use java.awt.image.BufferedImage

let near@Double -> Double -> Bool: { a, b | ((a - b) ~ java.lang.Math.abs) < 0.0001 }

// 計算
let v: (3.0, 4.0) ~ Game.V2
(v + v * 2 - v / 2, v$length) ~ seq ~ outln
let p: (90.0, 2.0) ~ Game.polar
((p$x, 0.0) ~ near, (p$y, 2.0) ~ near) ~ seq ~ outln
let r: (0.0, 0.0, 10.0, 10.0) ~ Game.Rect
let at: { x@Double, y@Double | (x, y, 5.0, 5.0) ~ Game.Rect }
((9.0, 9.0) ~ at ~ r$overlaps, (10.0, 0.0) ~ at ~ r$overlaps, (0.0, 9.9) ~ Game.V2 ~ r$contains) ~ seq ~ outln
((12.0, 0.0, 10.0) ~ Game.clamp, (-1.0, 0.0, 10.0) ~ Game.clamp) ~ seq ~ outln

// 乱数: 同じ種なら同じ値
let d: 7L ~ Game.Dice
(d$value = (7L ~ Game.Dice)$value, d$value = d$next$value) ~ seq ~ outln
let rolls: { i@Int | (2.0, 3.0) ~ ((i ~ toLong) ~ Game.Dice)$between } ~ (0..<100)$map ~ collect
({ x | x >= 2.0 && x < 3.0 } ~ rolls$all) ~ outln

// 音の波形
((440.0, 100) ~ Game.tone)$samples ~ outln
((440.0, 100) ~ Game.tone)$wave ~ java.lang.reflect.Array.getLength ~ outln

// 火花は、しばらくすると消える
let sparks: (v, 8, Color.RED, d) ~ Game.burst
(sparks$size, ((sparks, 0.1) ~ Game.spread)$size, ((sparks, 1.0) ~ Game.spread)$size) ~ seq ~ outln

// 場面: Enter で別の型の場面に移る
let End: [score@Double] {
    @Game.Scene {
        impl let update@Game.Input -> Self -> Game.Scene: { i, self | self }
        impl let draw@Game.Canvas -> Self -> Unit: { c, self | Color.BLUE ~ c$clear }
    }
}
let Move: [x@Double, taps@Int] {
    @Game.Scene {
        impl let update@Game.Input -> Self -> Game.Scene: { i, self |
            "ENTER" ~ i$hit ~ if { $x ~ End } {
                ($x + (("LEFT", "RIGHT") ~ i$axis) * 60.0 * i$dt, $taps + ("SPACE" ~ i$hit ~ if { 1 } { 0 })) ~ Move
            }
        }
        impl let draw@Game.Canvas -> Self -> Unit: { c, self |
            Color.BLACK ~ c$clear
            (($x, 20.0) ~ Game.V2, 5.0, Color.WHITE) ~ c$circle
            ((0.0, 0.0, 4.0, 4.0) ~ Game.Rect, Color.RED) ~ c$rect
        }
    }
}
let keys: { held@Seq<String>, pressed@Seq<String> | (held, pressed, Game.step) ~ Game.Input }
let first@Game.Scene: (10.0, 0) ~ Move
// 押した瞬間のキーは 1 コマだけ。右へ 1 秒で 60 進む
let later: (first, (#("RIGHT", "SPACE"), #("SPACE")) ~ keys, 120) ~ Game.advance
later ~ { m@Dyn | (((m$x, 70.0) ~ near), m$taps) ~ seq } ~ outln
later$sounds$size ~ outln
((later, (Game.noKeys, #("ENTER")) ~ keys, 5) ~ Game.advance) ~ { s@Dyn | (s, End) ~ is } ~ outln

let pixel: { s@Game.Scene, x@Int, y@Int | (((s, 100, 40) ~ Game.render) ~ { i@BufferedImage | (x, y) ~ i$getRGB }) = -1 }
((first, 10, 20) ~ pixel, (first, 70, 20) ~ pixel, (later, 70, 20) ~ pixel) ~ seq ~ outln

// 窓に置く部品: キーの出来事を受け取り、時間の分だけ進める
let stage: (first, 100, 40) ~ Game.stage
let type: { id@Int, code@Int |
    let e: (stage, id, 0L, 0, code, KeyEvent.CHAR_UNDEFINED) ~ KeyEvent
    stage$getKeyListeners ~ collect ~ for { l@java.awt.event.KeyListener | id = 401 ~ if { e ~ l$keyPressed } { e ~ l$keyReleased }; unit }
}
let wait: { seconds@Double | (stage$clock$last + ((seconds * 1000000000.0) ~ toLong)) ~ stage$frame }
let taps: { u | stage$scene ~ { m@Dyn | m$taps } }
(401, KeyEvent.VK_SPACE) ~ type
(401, KeyEvent.VK_SPACE) ~ type            // 押し続けたときのくり返しは数えない
0.05 ~ wait
unit ~ taps ~ outln
(402, KeyEvent.VK_SPACE) ~ type
(401, KeyEvent.VK_SPACE) ~ type
0.05 ~ wait
unit ~ taps ~ outln
stage$heldKeys ~ outln
stage$blur
(stage$heldKeys, stage$pressedKeys) ~ seq ~ outln
