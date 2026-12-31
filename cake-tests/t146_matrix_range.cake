// 行列の関数に、範囲の外の番号や使えない大きさを渡すと、理由の分かるエラーになる
use `matrix`

// エラーになったら、その文を表示する
let Job: [f@Function] { @java.util.concurrent.Callable { impl let call: { self | "" + (unit ~ self$f) } } }
let try: { name@String, f@Function |
    let t: (f ~ Job) ~ java.util.concurrent.FutureTask<java.util.concurrent.Callable>
    t$run
    t$state$name = "FAILED" ~ if {
        let lines: "\n" ~ t$exceptionNow$getMessage$split
        let msg: "msg: " ~ (lines#0)$split
        (name + ": エラー " + (msg#1)) ~ outln
    } { (name + ": " + t$resultNow) ~ outln }
}

let m: [| 1, 2, 3; 4, 5, 6 |]
("without 5,0", { u | (5, 0) ~ m$without }) ~ try
("without -1,0", { u | (-1, 0) ~ m$without }) ~ try
("without 0,3", { u | (0, 3) ~ m$without }) ~ try
("without 1行", { u | (0, 0) ~ [| 1, 2 |]$without }) ~ try
("block 1,1,2,2", { u | (1, 1, 2, 2) ~ m$block }) ~ try
("block 0,0,0,1", { u | (0, 0, 0, 1) ~ m$block }) ~ try
("block 0,0,-1,-1", { u | (0, 0, -1, -1) ~ m$block }) ~ try
("block -1", { u | (-1, 0, 1, 1) ~ m$block }) ~ try
("with 2,0", { u | (2, 0, 9.0) ~ m$with }) ~ try
("rowAt 2", { u | 2 ~ m$rowAt }) ~ try
("rowAt -1", { u | -1 ~ m$rowAt }) ~ try
("colAt 3", { u | 3 ~ m$colAt }) ~ try
("at 0,3", { u | (0, 3) ~ m$at }) ~ try
("zeros 0,2", { u | (0, 2) ~ Matrix.zeros }) ~ try
("zeros -1,-2", { u | (-1, -2) ~ Matrix.zeros }) ~ try
("identity 0", { u | 0 ~ Matrix.identity }) ~ try
("generate 65536", { u | (65536, 65536, { i, j | 0 }) ~ Matrix.generate }) ~ try
("row 空", { u | seq ~ Matrix.row }) ~ try
("column 空", { u | seq ~ Matrix.column }) ~ try
("diagonal 空", { u | seq ~ Matrix.diagonal }) ~ try
("ofRows 空", { u | seq ~ Matrix.ofRows }) ~ try
("ofRows 空の行", { u | #(seq, seq) ~ Matrix.ofRows }) ~ try
("ofValues 数", { u | (2, 2, #(1, 2, 3)) ~ Matrix.ofValues }) ~ try
("power 2x3", { u | 2 ~ m$power }) ~ try
("inverse 2x3", { u | m$inverse }) ~ try
("solve 行数", { u | [| 1; 2; 3 |] ~ [| 1, 0; 0, 1 |]$solve }) ~ try
("leastSquares 横長", { u | [| 1; 2 |] ~ m$leastSquares }) ~ try
("covariance 1行", { u | [| 1, 2 |]$covariance }) ~ try
("block 大", { u | (0, 1, 2, 2147483647) ~ m$block }) ~ try
("kron 大", { u | let b: (65537, 1) ~ Matrix.zeros; b ~ b$kronecker }) ~ try
("power 負", { u | -3 ~ [| 2, 0; 0, 1 |]$power }) ~ try
("power 最小", { u | (-2147483647 - 1) ~ [| 1, 0; 0, -1 |]$power }) ~ try
("power 特異", { u | -1 ~ [| 1, 1; 1, 1 |]$power }) ~ try
("without 端", { u | (1, 2) ~ m$without }) ~ try
("block 全体", { u | (0, 0, 2, 3) ~ m$block }) ~ try
