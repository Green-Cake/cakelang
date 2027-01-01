// エラーの行: 4, 6, 9, 14, 15, 16, 17, 22, 23, 24, 25, 29, 33, 33, 36
// 外側の関数へ戻る return は、その場で実行する関数にだけ渡せる
// 戻り値にする、変数に入れる、印のない関数に渡す
let keep: { n | { return n } }
let store: { n |
    let f: { return n }
    unit ~ f
}
let pass1: { n | { return n } ~ later; 1 }
let later: { f | unit ~ f }
let partial: { inline block, cond | cond ~ if { unit } { unit ~ block } }

let lazy: { xs |
    xs$map { return it }
    xs$filter { return true }
    let g: partial { return 1 }
    { return 2 } ~ java.lang.Runnable
    0
}

// inline の引数は、呼ぶか、inline の引数に渡すだけ
let bad1: { inline f | f }
let bad2: { inline f | { unit ~ f } }
let bad3: { inline f | let g: f; 1 }
let bad4: { inline f | f ~ later }

// 印のない関数は、印のある型の値にできない
let run1@inline (Unit -> Int) -> Int: { f | unit ~ f }
let run2@inline (Unit -> Int) -> Int: plainRun
let ok@(Unit -> Int) -> Int: run1

// 関数でない引数
let num: { inline n@Int | n }
let plainRun@(Unit -> Int) -> Int: { f | unit ~ f }
// 型の分からない関数には渡せない
let dyn: { xs | xs$each { return it }; 1 }
