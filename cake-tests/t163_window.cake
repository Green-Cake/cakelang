// OS の枠を使わない窓の、端をつかむ計算とボタン（画面を出さずに確かめられるもの）
("java.awt.headless", "true") ~ java.lang.System.setProperty
use `swing`

let least: (480, 320) ~ java.awt.Dimension
let show: { x, y | let e: (x, y, 1000, 800) ~ Swing.edgesAt; ((e$left, e$right, e$top, e$bottom) ~ seq, e$cursor) ~ seq ~ outln }
(2, 400) ~ show           // 左
(998, 400) ~ show         // 右
(500, 1) ~ show           // 上
(500, 799) ~ show         // 下
(10, 2) ~ show            // 角の近くは斜め
(997, 790) ~ show
(500, 400) ~ show         // 端ではない

let b: (100, 100, 1000, 800) ~ Swing.Box
let drag: { x, y, dx, dy | (b, dx, dy, least) ~ ((x, y, 1000, 800) ~ Swing.edgesAt)$resize ~ outln }
(998, 798, -100, 50) ~ drag
(1, 1, 30, 40) ~ drag
(2, 400, 5000, 99) ~ drag      // 最小の幅で止まり、右の端は動かない
(998, 400, -5000, 0) ~ drag
((1, 2, 3, 4) ~ java.awt.Rectangle) ~ Swing.Box.of ~ outln

#(Swing.WindowAction.Minimize, Swing.WindowAction.Maximize, Swing.WindowAction.Close) ~ for { a@Swing.WindowAction |
    (a$tip + " " + ((Swing.dark ~ a$hover) = Swing.dark$selection)) ~ outln
}

// マウスの動きを、まとめて受け取る
let p: unit ~ javax.swing.JPanel
(p, { m@Swing.Mouse | m ~ match { Press[e] => "押した " + e$getX ~ outln; Release[_] => "離した" ~ outln; _ => unit } }) ~ Swing.onMouse
#(501, 506, 502) ~ for { id@Int |
    (p, id, 0 ~ toLong, 0, 7, 8, 1, false) ~ java.awt.event.MouseEvent ~ p$dispatchEvent
}
