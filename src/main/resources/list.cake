// Seq の namespace（xs$name で呼べる）。
// size、map、filter、sort、groupBy などの基本の関数は Kotlin で書いてあり（NativeLibrary.kt）、ここにはそれ以外を置く。

namespace Seq {

    // Seq ならそのまま、1つの値なら [値]
    let caseSingle<Seq>: { s | s }
    let caseSingle<_>: { v | v ~ seq }

    // init から始めて、block が unit を返すまで次の値を作る: [init, init ~ block, …]
    let produceWithCurrent: { block, init |
        var out: seq
        var cur@_: init   // unit も入るので型は _
        loop {
            out: cur ~ out
            cur: cur ~ block
            (cur = unit) ~ not
        }
        out
    }

    // 平均以外の基本統計（数の Seq）: [個数, 合計, 平均, 最小, 最大]
    let stats: { self |
        ($size, $sum, $mean ? 0.0, $min ? 0, $max ? 0) ~ seq
    }

}
