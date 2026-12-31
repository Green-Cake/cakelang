// Cake Pon Pon の中身。窓には触れないので、Game.advance と Game.render だけでも動かせる。
//
// 場面は Title → Match → Over の順に移り、Match の途中で Paused に移れる。
// 戻る先は、場面の値をそのまま持っておく（Match の home は、始めたときの Title）。
use `game`
use java.awt.Color

namespace PonPon {
    let width: 960
    let height: 540
    let w: 960.0
    let h: 540.0

    let ground: (16, 18, 27) ~ Color
    let faint: (44, 50, 68) ~ Color
    let ink: (220, 226, 238) ~ Color
    let muted: (128, 138, 160) ~ Color
    let blue: (110, 168, 254) ~ Color
    let coral: (255, 138, 122) ~ Color

    let goal: 7                          // 先に取ったほうが勝つ点数
    let radius: 8.0                      // ボールの半径
    let paddleW: 12.0
    let paddleH: 88.0
    let margin: 40.0                     // 端からパドルまで
    let paddleSpeed: 560.0
    let serveSpeed: 420.0
    let topSpeed: 1050.0

    let middle@Double -> Game.V2: { y | (w / 2.0, y) ~ Game.V2 }

    // ---------- 相手 ----------

    let Rival: enum {
        Human
        Computer[speed@Double, slip@Double]        // 動く速さと、ねらいのずれの大きさ
    }
    let Level: [name@String, rival@Rival]
    let levels: #(
        ("よわい", (300.0, 78.0) ~ Rival.Computer) ~ Level,
        ("ふつう", (400.0, 62.0) ~ Rival.Computer) ~ Level,
        ("つよい", (540.0, 53.0) ~ Rival.Computer) ~ Level,
        ("ふたりで", Rival.Human) ~ Level
    )

    // ---------- 一時停止と結果 ----------

    // 後ろの場面を暗くして、その上に文字を出す
    let cover@Game.Canvas -> Game.Scene -> String -> String -> Color -> Unit: { c, back, title, hint, color |
        c ~ back$draw
        (c$area, (ground, 0.78) ~ Game.fade) ~ c$rect
        (title, 235.0 ~ middle, 60, color) ~ c$text
        (hint, 320.0 ~ middle, 20, muted) ~ c$text
    }

    let Paused: [game@Game.Scene, home@Game.Scene] {
        @Game.Scene {
            impl let update@Game.Input -> Self -> Game.Scene: { i, self |
                ("ENTER" ~ i$hit) || ("SPACE" ~ i$hit) || ("P" ~ i$hit) ~ if { $game } {
                    "ESCAPE" ~ i$hit ~ if { $home } { self }
                }
            }
            impl let draw@Game.Canvas -> Self -> Unit: { c, self | (c, $game, "一時停止", "Enter で続ける　　Esc でタイトルへ", ink) ~ cover }
        }
    }

    // again は、もう一度遊ぶときの場面
    let Over: [game@Game.Scene, again@Game.Scene, home@Game.Scene, title@String, color@Color, first@Bool] {
        @Game.Scene {
            impl let update@Game.Input -> Self -> Game.Scene: { i, self |
                "ENTER" ~ i$hit ~ if { $again } {
                    "ESCAPE" ~ i$hit ~ if { $home } { self ~ [first: false] }
                }
            }
            impl let draw@Game.Canvas -> Self -> Unit: { c, self | (c, $game, $title, "Enter でもう一度　　Esc でタイトルへ", $color) ~ cover }
            impl let sounds@Self -> Seq<Game.Tone>: { self | $first ~ if { #((330.0, 990.0, 600, 0.25) ~ Game.Tone) } { Game.silence } }
        }
    }

    // ---------- 対戦 ----------

    let Ball: [at@Game.V2, speed@Game.V2]

    // 中央から side（-1.0 は左、1.0 は右）へ打ち出すボール
    let serve@Double -> Game.Dice -> Ball: { side, dice |
        let v: ((-28.0, 28.0) ~ dice$between, serveSpeed) ~ Game.polar
        ((h / 2.0) ~ middle, (v$x * side, v$y) ~ Game.V2) ~ Ball
    }

    // left と right はパドルの中心の高さ、wait はボールが動き出すまでの秒数、
    // aim はコンピューターのねらいのずれ、tail はボールの通った所（新しい順）
    let Match: [
        level@Level, home@Game.Scene,
        left@Double, right@Double, ball@Ball, wait@Double,
        leftPoint@Int, rightPoint@Int, aim@Double,
        tail@Seq<Game.V2>, sparks@Seq<Game.Spark>, noise@Seq<Game.Tone>, dice@Game.Dice
    ] {
        let leftPaddle@Self -> Game.Rect: { self | ((margin + paddleW / 2.0, $left) ~ Game.V2, paddleW, paddleH) ~ Game.centered }
        let rightPaddle@Self -> Game.Rect: { self | ((w - margin - paddleW / 2.0, $right) ~ Game.V2, paddleW, paddleH) ~ Game.centered }

        // 高さ y のパドルを d だけ動かす
        let slide@Double -> Double -> Self -> Double: { y, d, self | (y + d, paddleH / 2.0, h - paddleH / 2.0) ~ Game.clamp }

        let movePaddles@Game.Input -> Self -> Self: { i, self |
            let ws: ("W", "S") ~ i$axis
            let arrows: ("UP", "DOWN") ~ i$axis
            let reach: paddleSpeed * i$dt
            $level$rival ~ match {
                Human => self ~ [left: ($left, ws * reach) ~ self$slide, right: ($right, arrows * reach) ~ self$slide]
                Computer[speed, _] => {
                    // 1 人のときは、どちらのキーでも動かせる
                    let mine: (ws + arrows, -1.0, 1.0) ~ Game.clamp
                    let limit: speed * i$dt
                    // ボールが来るまでは中央で待つ
                    let coming: $ball$speed$x > 0.0 && $ball$at$x > w * 0.4
                    let target: coming ~ if { $ball$at$y + $aim } { h / 2.0 }
                    self ~ [left: ($left, mine * reach) ~ self$slide, right: ($right, (target - $right, -limit, limit) ~ Game.clamp) ~ self$slide]
                }
            }
        }

        // ボールを 1 コマ動かし、壁とパドルで跳ね返す
        let moveBall@Double -> Self -> Self: { dt, self |
            let from: $ball$at
            let v: $ball$speed
            let to: from + v * dt
            let kept: self ~ [tail: 14 ~ (from ~ $tail$prepend)$take ~ collect]
            let l: self$leftPaddle
            let r: self$rightPaddle
            // この 1 コマで、パドルの表の面を越えたか（速くてもすり抜けない）
            let meets: { y@Double | ((to$y - y) ~ java.lang.Math.abs) <= paddleH / 2.0 + radius }
            v$x < 0.0 && from$x - radius >= l$right && to$x - radius < l$right && ($left ~ meets) ~ if {
                ((l$right + radius, to$y) ~ Game.V2, $left, 1.0, blue) ~ kept$bounce
            } {
                v$x > 0.0 && from$x + radius <= r$x && to$x + radius > r$x && ($right ~ meets) ~ if {
                    ((r$x - radius, to$y) ~ Game.V2, $right, -1.0, coral) ~ kept$bounce
                } {
                    to$y < radius && v$y < 0.0 ~ if { ((to$x, radius) ~ Game.V2) ~ kept$wall } {
                        to$y > h - radius && v$y > 0.0 ~ if { ((to$x, h - radius) ~ Game.V2) ~ kept$wall } {
                            kept ~ [ball: (to, v) ~ Ball]
                        }
                    }
                }
            }
        }
        let wall@Game.V2 -> Self -> Self: { at, self |
            self ~ [ball: (at, ($ball$speed$x, -$ball$speed$y) ~ Game.V2) ~ Ball, noise: #((220.0, 40) ~ Game.tone)]
        }
        // 高さ y のパドルで跳ね返す。端に当てるほど急な角度になり、打つたびに速くなる
        let bounce@Game.V2 -> Double -> Double -> Color -> Self -> Self: { at, y, side, color, self |
            let off: ((at$y - y) / (paddleH / 2.0 + radius), -1.0, 1.0) ~ Game.clamp
            let speed: ($ball$speed$length * 1.06, topSpeed) ~ java.lang.Math.min
            let v: (off * 52.0, speed) ~ Game.polar
            let slip: $level$rival ~ match { Human => 0.0; Computer[_, s] => s }
            self ~ [
                ball: (at, (v$x * side, v$y) ~ Game.V2) ~ Ball,
                aim: (-slip, slip) ~ $dice$between,
                dice: $dice$next,
                sparks: ((at, 12, color, $dice) ~ Game.burst) ~ $sparks$concat ~ collect,
                noise: #((440.0 + speed * 0.3, 60) ~ Game.tone)
            ]
        }

        // ボールが端から出たら点を入れて、取られたほうへ打ち出す
        let judge@Self -> Game.Scene: { self |
            $ball$at$x < -radius * 3.0 ~ if { (0, 1, coral) ~ self$score } {
                $ball$at$x > w + radius * 3.0 ~ if { (1, 0, blue) ~ self$score } { self }
            }
        }
        let score@Int -> Int -> Color -> Self -> Game.Scene: { a, b, color, self |
            let edge: ((a = 1 ~ if { w } { 0.0 }), $ball$at$y) ~ Game.V2
            let next: self ~ [
                leftPoint: $leftPoint + a, rightPoint: $rightPoint + b,
                ball: (a = 1 ~ if { 1.0 } { -1.0 }, $dice) ~ serve, wait: 1.0, aim: 0.0,
                tail: Game.noTrail, dice: $dice$next,
                sparks: (edge, 36, color, $dice) ~ Game.burst,
                noise: #(a = 1 ~ if { (440.0, 880.0, 260, 0.25) ~ Game.Tone } { (330.0, 110.0, 320, 0.25) ~ Game.Tone })
            ]
            next$leftPoint >= goal || next$rightPoint >= goal ~ if {
                let title: $level$rival ~ match {
                    Human => a = 1 ~ if { "左の勝ち" } { "右の勝ち" }
                    Computer[_, _] => a = 1 ~ if { "あなたの勝ち！" } { "コンピューターの勝ち" }
                }
                (next ~ [ball: $ball, sparks: Game.noSparks, noise: Game.silence], next$again, $home, title, color, true) ~ Over
            } { next }
        }

        // 同じ相手との、はじめからの対戦
        let again@Self -> Self: { self |
            self ~ [left: h / 2.0, right: h / 2.0, leftPoint: 0, rightPoint: 0, sparks: Game.noSparks, noise: Game.silence]
        }

        @Game.Scene {
            impl let update@Game.Input -> Self -> Game.Scene: { i, self |
                let quiet: self ~ [noise: Game.silence]
                ("ESCAPE" ~ i$hit) || ("P" ~ i$hit) || ("BLUR" ~ i$hit) ~ if { (quiet, $home) ~ Paused } {
                    let m: i ~ (quiet ~ [sparks: ($sparks, i$dt) ~ Game.spread])$movePaddles
                    $wait > 0.0 ~ if { m ~ [wait: $wait - i$dt] } { (i$dt ~ m$moveBall)$judge }
                }
            }
            impl let sounds@Self -> Seq<Game.Tone>: { self | $noise }
            impl let draw@Game.Canvas -> Self -> Unit: { c, self |
                ground ~ c$clear
                // 中央の点線
                0..<14 ~ for { i@Int | (((w / 2.0, 20.0 + i * 38.5) ~ Game.V2, 4.0, 18.0) ~ Game.centered, 2.0, faint) ~ c$round }
                ($leftPoint ~ str, (w / 2.0 - 90.0, 70.0) ~ Game.V2, 72, (blue, 0.75) ~ Game.fade) ~ c$text
                ($rightPoint ~ str, (w / 2.0 + 90.0, 70.0) ~ Game.V2, 72, (coral, 0.75) ~ Game.fade) ~ c$text
                $tail ~ forIndexed { p | (p$v, radius * (1.0 - p$i / 16.0), (ink, 0.22 * (1.0 - p$i / 14.0)) ~ Game.fade) ~ c$circle }
                $sparks ~ for { s@Game.Spark | c ~ s$draw }
                (self$leftPaddle, paddleW / 2.0, blue) ~ c$round
                (self$rightPaddle, paddleW / 2.0, coral) ~ c$round
                ($ball$at, radius, ink) ~ c$circle
                unit
            }
        }
    }

    let newMatch@Level -> Game.Scene -> Game.Dice -> Match: { level, home, dice |
        let side: dice$next$value < 0.5 ~ if { -1.0 } { 1.0 }
        (level, home, h / 2.0, h / 2.0, (side, dice) ~ serve, 1.0, 0, 0, 0.0, Game.noTrail, Game.noSparks, Game.silence, dice$next$next) ~ Match
    }

    // ---------- タイトル ----------

    let Title: [choice@Int, dice@Game.Dice, noise@Seq<Game.Tone>] {
        @Game.Scene {
            impl let update@Game.Input -> Self -> Game.Scene: { i, self |
                // 遊ぶたびに違う展開になるように、待っている間も乱数を進める
                let base: self ~ [dice: $dice$next, noise: Game.silence]
                let move: ("DOWN" ~ i$hit) || ("S" ~ i$hit) ~ if { 1 } { ("UP" ~ i$hit) || ("W" ~ i$hit) ~ if { -1 } { 0 } }
                ("ENTER" ~ i$hit) || ("SPACE" ~ i$hit) ~ if { (levels#$choice, base, $dice) ~ newMatch } {
                    move = 0 ~ if { base } {
                        base ~ [choice: ($choice + move + levels$size) % levels$size, noise: #((520.0, 40) ~ Game.tone)]
                    }
                }
            }
            impl let sounds@Self -> Seq<Game.Tone>: { self | $noise }
            impl let draw@Game.Canvas -> Self -> Unit: { c, self |
                ground ~ c$clear
                (((margin + 6.0, 170.0) ~ Game.V2, paddleW, paddleH) ~ Game.centered, 6.0, blue) ~ c$round
                (((w - margin - 6.0, 370.0) ~ Game.V2, paddleW, paddleH) ~ Game.centered, 6.0, coral) ~ c$round
                ("CAKE PON PON", 120.0 ~ middle, 84, ink) ~ c$text
                levels ~ forIndexed { l |
                    let y: 230.0 + l$i * 50.0
                    let on: l$i = $choice
                    on ~ if { ((y ~ middle, 230.0, 42.0) ~ Game.centered, 21.0, faint) ~ c$round }
                    (l$v$name, y ~ middle, 24, on ~ if { ink } { muted }) ~ c$text
                }
                ("↑ ↓ で選んで Enter", 446.0 ~ middle, 17, muted) ~ c$text
                ("動かす: W / S か ↑ / ↓（ふたりのときは 左が W / S、右が ↑ / ↓）", 478.0 ~ middle, 15, muted) ~ c$text
                ("P 一時停止　　M 音を消す", 504.0 ~ middle, 15, muted) ~ c$text
            }
        }
    }
    let title@Game.Dice -> Title: { dice | (1, dice, Game.silence) ~ Title }
}
