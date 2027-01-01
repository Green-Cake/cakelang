// ファイルとフォルダー
//
//   use `file`
//   let dir: "data" ~ Path
//   let p: dir / "memo.txt"                 data/memo.txt
//   ("こんにちは" ~ p$write)$get
//   p$read ? ""                             こんにちは
//   dir$list$get$map { f | f$name }         名前の順
//
// 失敗するかもしれない操作は Result を返す（ファイルがない、権限がないなど）。
// 文字は UTF-8、改行は \n で書く。区切りは、Windows でも / で表示する。
use `time`

let Path: [text@String] {
    // ---------- 場所 ----------

    @Div<String, Self> { impl let div: { s, self | s ~ $java$resolve<String> ~ ofJava } }
    @Div<Self, Self> { impl let div: { p, self | p$java ~ $java$resolve<java.nio.file.Path> ~ ofJava } }
    @Show { impl let show: { self | $text } }
    // Windows では、大文字と小文字、/ と \ の違いを区別しない（OS の規則に合わせる）
    @Eq { impl let eq: { o, self | o$java ~ $java$equals } }
    @Hash { impl let hash: { self | $java$hashCode } }
    @Ord { impl let compare: { o, self | o$java ~ $java$compareTo<java.nio.file.Path> } }

    let java@Self -> java.nio.file.Path: { self | ($text ~ java.io.File<String>)$toPath }
    let ofJava@java.nio.file.Path -> Self: { p |
        let s: p ~ str
        (java.io.File.separator = "\\" ~ if { ("\\", "/") ~ s$replaceAll } { s }) ~ Self
    }

    // "a/memo.tar.gz" の name は memo.tar.gz、stem は memo.tar、ext は gz
    let name@Self -> String: { self | let n: $java$getFileName; (n, java.nio.file.Path) ~ is ~ if { n ~ str } { "" } }
    let stem@Self -> String: { self | let n: self$name; let i: "." ~ n$lastIndexOf<String>; i > 0 ~ if { (0, i) ~ n$substring } { n } }
    let ext@Self -> String: { self | let n: self$name; let i: "." ~ n$lastIndexOf<String>; i > 0 ~ if { (i + 1, n$length) ~ n$substring } { "" } }
    let parent@Self -> Self?: { self | let p: $java$getParent; (p, java.nio.file.Path) ~ is ~ if { p ~ ofJava } }
    // .. や . を片づけた、ルートからの場所
    let absolute@Self -> Self: { self | $java$toAbsolutePath$normalize ~ ofJava }
    // 拡張子を替える: "png" ~ p$withExt
    let withExt@String -> Self -> Self: { e, self |
        let n: self$stem + (e = "" ~ if { "" } { "." + e })
        self$parent ~ match { Value[d] => d / n; Null => n ~ Self }
    }

    let current@Unit -> Self: { _ | ("." ~ Self)$absolute }
    let home@Unit -> Self: { _ | ("user.home" ~ java.lang.System.getProperty<String>) ~ java.io.File<String> ~ { f | f$toPath ~ ofJava } }
    // 新しい空のフォルダーを、一時ファイルの場所に作る
    let makeTemp@Unit -> Result<Self>: { _ | (unit ~ org.crpth.cake.FileOps.makeTemp)$get ~ ofJava }

    // ---------- 調べる ----------

    let exists@Self -> Bool: { self | $java$toFile$exists }
    let isFile@Self -> Bool: { self | $java$toFile$isFile }
    let isDir@Self -> Bool: { self | $java$toFile$isDirectory }
    // バイト数
    let size@Self -> Result<Long>: { self | ($java ~ java.nio.file.Files.size)$get }
    let modified@Self -> Result<DateTime>: { self | ($java ~ org.crpth.cake.FileOps.modified)$get ~ DateTime.ofEpochMillis }

    // ---------- 読み書き ----------

    let read@Self -> Result<String>: { self | ($java ~ java.nio.file.Files.readString<java.nio.file.Path>)$get }
    // 行の Seq（\n でも \r\n でもよい）
    let readLines@Self -> Result<Seq<String>>: { self | ($java ~ java.nio.file.Files.readAllLines<java.nio.file.Path>)$get ~ collect }
    // 上書きする。フォルダーは作らない（先に $makeDirs）
    let write@String -> Self -> Result<Unit>: { s, self | (($java, s) ~ org.crpth.cake.FileOps.write)$get; unit }
    let append@String -> Self -> Result<Unit>: { s, self | (($java, s) ~ org.crpth.cake.FileOps.append)$get; unit }
    // 要素を 1 行ずつ書く。最後の行にも改行を付ける
    let writeLines@Seq -> Self -> Result<Unit>: { lines, self |
        let b: unit ~ java.lang.StringBuilder<>
        lines ~ for { l | (l ~ str) ~ b$append<String>; "\n" ~ b$append<String> }
        (b$toString ~ self$write)$get
    }

    // ---------- フォルダー ----------

    // 中のファイルとフォルダー。名前の順
    let list@Self -> Result<Seq<Self>>: { self | ($java ~ org.crpth.cake.FileOps.list)$get ~ collect ~ { ps@Seq<java.nio.file.Path> | ps$map { p | p ~ ofJava } ~ collect } }
    // 中のすべてのファイル（フォルダーは含まない）。奥のフォルダーの中も
    let walk@Self -> Result<Seq<Self>>: { self |
        let ps@Seq<java.nio.file.Path>: ($java ~ org.crpth.cake.FileOps.tree)$get ~ collect
        ps$filter { p | p$toFile$isFile } ~ { fs@Seq<java.nio.file.Path> | fs$map { p | p ~ ofJava } ~ collect }
    }
    // 途中のフォルダーも作る。もうあってもよい
    let makeDirs@Self -> Result<Unit>: { self | ($java ~ org.crpth.cake.FileOps.makeDirs)$get; unit }

    // ---------- 動かす、消す ----------

    // 行き先がもうあれば Error
    let copyTo@Path -> Self -> Result<Unit>: { to, self | (($java, to$java) ~ org.crpth.cake.FileOps.copy)$get; unit }
    let moveTo@Path -> Self -> Result<Unit>: { to, self | (($java, to$java) ~ org.crpth.cake.FileOps.move)$get; unit }
    // ファイルか、空のフォルダーを消す。なければ Error
    let delete@Self -> Result<Unit>: { self | ($java ~ java.nio.file.Files.delete)$get; unit }
    // フォルダーの中身もすべて消す
    let deleteAll@Self -> Result<Unit>: { self | ($java ~ org.crpth.cake.FileOps.deleteAll)$get; unit }
}
