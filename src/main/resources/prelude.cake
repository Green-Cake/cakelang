use `dataframe`

let do: { block |
    (block, List) ~ is ~ if {
        (unit ~ block) ~ do
    } ? (block, Function) ~ is ~ if {
        (unit ~ block) ~ do
    } ? block
}

let pass: { unit }

let not: { cond |
    cond ~ if { false } ? true
}

namespace String {
    let splitByComma: "," ~ split
}

namespace IO {

    let File: `java.io.File`<String>
    let FileReader: `java.io.FileReader`<File>
    let BufferedReader: `java.io.BufferedReader`<`java.io.Reader`>

    let streamLines: { path |
        let file: path ~ File
        let reader: file ~ FileReader ~ BufferedReader
        reader$lines
    }

    let readCsv: { pathOrLines |

        let lines:
            (pathOrLines, String) ~ is ~ if { pathOrLines ~ streamLines ~ collect } ?
            (pathOrLines, `java.util.stream.Stream`) ~ is ~ if { pathOrLines } ?
            panic { "function readCsv requests a argument as String or Stream!" }

        let (firstLine, _rest): lines

        (firstLine ~ String.splitByComma, rest ~ readCsvWithoutHeaders) ~ DataFrame.of

    }

    let readCsvWithoutHeaders: { lines |
        lines$map { line |
            (line ~ String.splitByComma)$map { e |
                e ~ tryInt ? e ~ tryDouble ? e
            }
        }
    }

}