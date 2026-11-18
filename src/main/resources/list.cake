namespace List {

    let isEmpty: { self | self$size = 0 }

    // 各要素に f を適用したリスト
    let map: { self, f |
        (f, self) ~ map!
    }

    // pred が true になる要素だけのリスト
    let filter: { self, pred |
        (pred, self) ~ filter!
    }

    // 結合的な演算 f(a, b) で1つにまとめる（空リストは 0）
    let reduce: { self, f |
        let n: self$size
        (n = 0) ~ if { return 0 }
        (n = 1) ~ if { return (self#0) }
        let h: n / 2
        let a: f ~ (h ~ self$take)$reduce
        let b: f ~ (h ~ self$drop)$reduce
        (a, b) ~ f
    }

    // x と等しい最初の要素の位置（なければ -1）
    let indexOf: { self, x |
        (self, x) ~ indexOf!
    }

    // i 番目を x に置き換えたリスト
    let set: { self, i, x |
        let left: x ~ (i ~ self$take)$append
        let right: (i + 1) ~ self$drop
        right ~ left$concat
    }

    let mapIndexed: { self, f | (f, self) ~ mapIndexed! }

}