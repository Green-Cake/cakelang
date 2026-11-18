use `list`

let DataFrame: [rows@List, rowCount@Int, columnCount@Int, titles@List] {

    // ---- 作る ----
    // (タイトルのリスト, 行のリスト) ~ DataFrame.of
    let of: { titles, rows | (rows, rows$size, titles$size, titles) ~ Self }

    // ---- 取り出す ----
    let row: { self, r | (self$rows)#r }                        // r 行目（リスト）
    let column: { self, c | self$rows$map { r | r#c } }         // c 列目（リスト）
    let get: { self, c, r | (r ~ self$row)#c }                  // c 列 r 行のセル

    // タイトルから列の位置を引く（なければ -1）
    let columnIndex: { self, title | title ~ self$titles$indexOf }
    let col: { self, title | title ~ self$columnIndex ~ self$column }
    let getBy: { self, title, r |
        let c: title ~ self$columnIndex
        (r ~ self$row)#c
    }

    // ---- 切り出す ----
    // 先頭の n 行
    let head: { self, n |
        let rows2: n ~ self$rows$take
        (rows2, rows2$size, self$columnCount, self$titles) ~ Self
    }

    // 末尾の n 行
    let tail: { self, n |
        let k: self$rowCount - n
        (k < 0) ~ if { return self }
        let rows2: k ~ self$rows$drop
        (rows2, rows2$size, self$columnCount, self$titles) ~ Self
    }

    // 指定したタイトルの列だけ（#("name", "score") ~ df$select）
    let select: { self, names |
        let idx: names$map { t | t ~ self$columnIndex }
        let rows2: self$rows$map { r | idx$map { i | r#i } }
        (rows2, self$rowCount, names$size, names) ~ Self
    }

    // 行を条件で絞る（pred は行（リスト）を受け取って true / false を返す）
    let where: { self, pred |
        let kept: pred ~ self$rows$filter
        (kept, kept$size, self$columnCount, self$titles) ~ Self
    }

    // 列の値を条件で絞る（pred はセルを受け取る）
    let whereColumn: { self, title, pred |
        let i: title ~ self$columnIndex
        self$where { r | (r#i) ~ pred }
    }

    // ---- 変える ----
    // 列の各セルに f を適用する
    let mapColumn: { self, title, f |
        let i: title ~ self$columnIndex
        let rows2: self$rows$map { r | (i, ((r#i) ~ f)) ~ r$set }
        (rows2, self$rowCount, self$columnCount, self$titles) ~ Self
    }

    // 行を末尾に足す
    let addRow: { self, newRow |
        ((newRow ~ self$rows$append), self$rowCount + 1, self$columnCount, self$titles) ~ Self
    }

    // 列を末尾に足す（values は行と同じ長さのリスト）
    let addColumn: { self, title, values |
        let rows2: self$rows$mapIndexed { i, r | (values#i) ~ r$append }
        (rows2, self$rowCount, self$columnCount + 1, (title ~ self$titles$append)) ~ Self
    }

    // ---- 集計する ----
    let sum: { self, title | ({ a, b | a + b }) ~ (title ~ self$col)$reduce }

    let mean: { self, title |
        let total: title ~ self$sum
        (total * 1.0) / self$rowCount
    }

    let min: { self, title |
        ({ a, b | (b < a) ~ if { return b }; a }) ~ (title ~ self$col)$reduce
    }

    let max: { self, title |
        ({ a, b | (b > a) ~ if { return b }; a }) ~ (title ~ self$col)$reduce
    }

    // ---- 表示する（タブ区切り）----
    let show: { self |
        let line: { cells |  cells$reduce{ a, b | a + "\t" + b } }
        self$titles ~ line ~ outln
        self$rows$map { r | r ~ line ~ outln }
        self
    }
}