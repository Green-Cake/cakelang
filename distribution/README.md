# Cake @version@

JVM で動く静的型付きのプログラミング言語 Cake の処理系です。

## 使い方

1. Java 24 以上を入れます（<https://adoptium.net/> など）。
2. この zip を好きな場所に展開し、中の `bin` フォルダーを PATH に加えます。
3. `cake examples/hello.cake` で、例が動きます。

| コマンド | 動き |
|---|---|
| `cake` | 対話モード。1 行ずつ打って、すぐに結果を見る（`:help` で使い方） |
| `cake ファイル`、`cake run ファイル` | 型検査をしてコンパイルし、その場で実行する |
| `cake check ファイル` | 型検査をしてから、インタプリタで実行する |
| `cake itr ファイル` | 型検査をせずに、インタプリタで実行する |
| `cake jar ファイル 出力.jar [パッケージ]` | 単独で動く jar に書き出す |
| `cake --version` | 版を表示する |

Java は、JAVA_HOME があればそれを、なければ PATH のものを使います。

文法の説明とソースは <https://github.com/Green-Cake/cakelang> にあります。この版のソースは、タグ `v@version@` です。

## ライセンス

- Cake: GNU Affero General Public License v3.0（`LICENSE`）
- `lib/kotlin-stdlib.jar`（Kotlin の標準ライブラリ、JetBrains）: Apache License 2.0（`licenses/Apache-2.0.txt`）
