use `list`

// 関数（や Seq）なら呼び出して、その結果をまた do する。それ以外の値はそのまま
let do<Seq>: { block | (unit ~ block) ~ do }
let do<Function>: { block | (unit ~ block) ~ do }
let do<_>: { v | v }

let run: { block |
    unit ~ block
}

let pass: { unit }

let not: { cond |
    cond ~ if { false } ? true
}

// maybeUnit が unit なら block の値、それ以外ならその値: x ~ ifUnit { 代わりの値 }
let ifUnit<Function, Unit>: { block, u | unit ~ block }
let ifUnit<Function, _>: { block, v | v }

let WithIndex: [i@Int, v@_]

let withIndex: { l |
    l ~ mapIndexed! { i, v | (i, v) ~ WithIndex }
}

let forIndexed: { block |
    withIndex & (block ~ for)
}

namespace String {
    let splitByComma: "," ~ split
}

namespace IO {

    use `dataframe`

    let File: java.io.File<String>
    let FileReader: java.io.FileReader<File>
    let BufferedReader: java.io.BufferedReader<java.io.Reader>

    // path: absolute or relative path of the target file.
    let streamLines: { path |
        let reader: (path ~ File ~ FileReader)$get ~ BufferedReader
        reader$lines
    }

    let readLines: { path | path ~ streamLines ~ collect }

    // lines の各要素を 1 行ずつ書く（上書き）
    let PrintWriter: java.io.PrintWriter<String>
    let writeLines: { path, lines |
        let w: (path ~ PrintWriter)$get
        lines ~ for { l | (l ~ str) ~ w$println<String> }
        w$close
        unit
    }

    // ファイル全体を 1 つの文字列として読み書きする（UTF-8）
    let readText: { path | ((path ~ File)$toPath ~ java.nio.file.Files.readString)$get }
    let writeText: { path, text |
        let w: (path ~ PrintWriter)$get
        (text ~ str) ~ w$print<String>
        w$close
        unit
    }

    // CSV を読む: ファイルのパス、行の Stream、行の Seq のどれか
    let readCsv<String>: { path | path ~ readLines ~ DataFrame.of }
    let readCsv<java.util.stream.Stream>: { lines | lines ~ collect ~ DataFrame.of }
    let readCsv<Seq>: { lines | lines ~ DataFrame.of }

}