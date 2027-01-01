package org.crpth.cake.compile

import org.crpth.cake.CakeError
import org.crpth.cake.CakeRuntime
import org.crpth.cake.SourcePos
import java.io.File

/**
 * エディタのためのもの: ソースを実行せずに、構文と型を調べる（editors/intellij から使う）。
 * Seq と Maybe はプロセスに 1 つなので、ランタイムを同時に 2 つ使わないように、1 つずつ順に行う
 */
object CakeCheck {

    /** 見つかった問題。file は調べたファイルの name か、use した先のファイル。場所が分からなければ、line は 0 */
    class Problem(val message: String, val file: String, val line: Int, val column: Int, val warning: Boolean)

    /**
     * baseDir にある name というファイルの中身が text だとして調べる。型エラーはまとめて、構文エラーは最初の 1 つだけを返す。
     * unsaved は、use する先のファイルのうち、まだ保存していないもの（正規のパス → 中身）
     */
    @Synchronized
    fun check(text: String, name: String, baseDir: File, unsaved: Map<String, String> = emptyMap()): List<Problem> {
        val problems = ArrayList<Problem>()
        fun add(message: String, pos: SourcePos?, warning: Boolean) {
            problems += Problem(message, pos?.file ?: name, pos?.line ?: 0, pos?.col ?: 0, warning)
        }
        val files = StringSourceSet(name, text, baseDir)
        val sources = object : CakeSourceSet by files {
            override fun read(key: String): Pair<String, String> =
                unsaved[key]?.takeIf { key != files.mainKey }?.let { File(key).name to it } ?: files.read(key)
        }
        try {
            val rt = CakeRuntime(baseDir)
            rt.onWarning = { message, pos -> add(message, pos, true) }
            CakeTypeChecker(rt.scope.localNames().toSet(), rt).check(CakeLinker.collect(sources))
        } catch (e: CakeError) {
            for (x in e.all) add(x.reason, x.trace.firstOrNull(), false)
        }
        return problems
    }

    /** いつも使える名前（組み込みの関数と型）*/
    @Synchronized
    fun builtinNames(): Set<String> = CakeRuntime(File(".")).scope.localNames().toSet()
}
