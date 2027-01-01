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

    // 行の Seq（UTF-8）。ファイルの読み書きは、ほかは file.cake にある
    let readLines: { path | (((path ~ java.io.File<String>)$toPath ~ java.nio.file.Files.readAllLines<java.nio.file.Path>)$get) ~ collect }

    // CSV を読む: ファイルのパス、行の Stream、行の Seq のどれか
    let readCsv<String>: { path | path ~ readLines ~ DataFrame.of }
    let readCsv<java.util.stream.Stream>: { lines | lines ~ collect ~ DataFrame.of }
    let readCsv<Seq>: { lines | lines ~ DataFrame.of }

}