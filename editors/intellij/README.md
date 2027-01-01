# IntelliJ の Cake プラグイン

`.cake` ファイルを IntelliJ で書きやすくするプラグインです。Cake の処理系も入っているので、ほかに用意するものはありません。IntelliJ IDEA など、JetBrains の IDE の 2026.1 以降で使えます。

## できること

- **色付け**: キーワード、文字列、型、引数、メンバーなど。色は Settings → Editor → Color Scheme → Cake で変えられます。
- **エラーの表示**: 書いている途中の構文エラー、型エラー、警告を、その場所に出します。プログラムは実行しません。
- **実行**: 行の横の実行ボタンか、ファイルの右クリックから。出力の `main.cake:3:5` を押すと、その場所に移ります。
- **宣言への移動**: 名前や ``use `lib/a` `` を Ctrl+クリック。標準ライブラリの中も見られます。
- **補完**: 使える名前、キーワード、`$` と `.` の後のメンバー。
- **そのほか**: 対応する括弧、コメントの切り替え（Ctrl+/）、折りたたみ、ファイルの構造の一覧。

## 入れ方

1. このフォルダーで `gradlew buildPlugin` を実行します。`build/distributions/` に zip ができます。
2. IntelliJ の Settings → Plugins → 歯車 → Install Plugin from Disk… で、その zip を選びます。

はじめてのビルドでは、IntelliJ の本体をダウンロードします。入っている IntelliJ を使うなら、`-Pidea=フォルダー` で場所を渡してください。

```
gradlew buildPlugin "-Pidea=C:/Program Files/JetBrains/IntelliJ IDEA"
```

`.cake` を自分でファイルタイプに登録していた場合は、そちらが優先されます。Settings → Editor → File Types で、その登録から `*.cake` を外してください。

## 今の制限

- 構文エラーは最初の 1 つだけが出て、直すまで型エラーは出ません。
- 移動と補完は、名前だけで探します。`p$` の後には `p` の型に関係なく、使えるファイルのすべてのメンバーが出ます。Kotlin で書かれた組み込みのメンバー（`$size` など）と Java のメンバーは出ません。
- 名前の変更（Rename）と、使っている所の検索はできません。

## 開発

- `gradlew test` … IntelliJ の部品の上で動かすテスト。リポジトリのすべての `.cake` を読めることも確かめます。
- `gradlew runIde` … プラグインを入れた、お試し用の IntelliJ を起動します。
- `gradlew verifyPlugin "-PverifyIdes=フォルダー"` … その IDE で使えない機能を呼んでいないかを調べます。関係するプラグインを 1 GB ほどダウンロードし、数分かかります。

処理系のソースは、リポジトリの `src/main` をそのまま使っています（`cake/build.gradle.kts`）。検査の入口は `CakeCheck` です。
