// math ライブラリ
use `math`
(-3 ~ Math.abs, 3000000000L ~ Math.abs, -2.5 ~ Math.abs) ~ seq ~ outln
(-3 ~ Math.sign, 0.0 ~ Math.sign, 9L ~ Math.sign) ~ seq ~ outln
((1, 2) ~ Math.max, (1.5, 2.0) ~ Math.min, (15, 0, 10) ~ Math.clamp, (-1.0, 0.0, 1.0) ~ Math.clamp) ~ seq ~ outln
(2.5 ~ Math.round, -2.5 ~ Math.round, 2.4 ~ Math.round, (1.005, 2) ~ Math.roundTo, (1234.5, -2) ~ Math.roundTo, (123456.0, 3) ~ Math.significant) ~ seq ~ outln
((1.0 / 0.0) ~ Math.round, (0.0 / 0.0) ~ Math.round) ~ seq ~ outln
((2.0, 10.0) ~ Math.pow, (8.0, 2.0) ~ Math.log, (3.0, 4.0) ~ Math.hypot, 100.0 ~ Math.log10) ~ seq ~ outln
((90.0 ~ Math.radians ~ Math.sin, 1.0) ~ Math.near, (0.1 + 0.2, 0.3) ~ Math.near, (1.0, 1.1) ~ Math.near, (0.0 / 0.0, 1.0) ~ Math.near) ~ seq ~ outln
((-1, 5) ~ Math.mod, (12, -18) ~ Math.gcd, (4, 6) ~ Math.lcm, (0, 3) ~ Math.lcm) ~ seq ~ outln
(1..60 ~ filter { n | n ~ Math.isPrime }) ~ collect ~ outln
(2147483647 ~ Math.isPrime, 25 ~ Math.isPrime, 0 ~ Math.isPrime) ~ seq ~ outln
(20 ~ Math.factorial, 0 ~ Math.factorial, (5, 2) ~ Math.choose, (60, 30) ~ Math.choose, (3, 5) ~ Math.choose) ~ seq ~ outln
(0.0, 10.0, 0.25) ~ Math.lerp ~ outln
(0.0 / 0.0, 1.0 / 0.0) ~ Math.near ~ outln
(3.0, 5) ~ { x, n | (x, n ~ toDouble) ~ Math.pow } ~ outln

// 利用する側では、同じ名前の Java のクラスも別の名前で使える
let J: java.lang.Math
-1.5 ~ J.abs ~ outln
