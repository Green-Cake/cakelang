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
        run(text, name, baseDir, unsaved, false) { message, pos, warning ->
            problems += Problem(message, pos?.file ?: name, pos?.line ?: 0, pos?.col ?: 0, warning)
        }
        return problems
    }

    /** 調べ終わった型検査。構文エラーがあれば null */
    private fun run(text: String, name: String, baseDir: File, unsaved: Map<String, String>, guessing: Boolean, add: (String, SourcePos?, Boolean) -> Unit): CakeTypeChecker? {
        val files = StringSourceSet(name, text, baseDir)
        val sources = object : CakeSourceSet by files {
            override fun read(key: String): Pair<String, String> =
                unsaved[key]?.takeIf { key != files.mainKey }?.let { File(key).name to it } ?: files.read(key)
        }
        var checker: CakeTypeChecker? = null
        try {
            val rt = CakeRuntime(baseDir)
            rt.onWarning = { message, pos -> add(message, pos, true) }
            val program = CakeLinker.collect(sources)
            checker = CakeTypeChecker(rt.scope.localNames().toSet(), rt)
            checker.guessing = guessing
            checker.check(program)
        } catch (e: CakeError) {
            for (x in e.all) add(x.reason, x.trace.firstOrNull(), false)
        }
        return checker
    }

    /** 補完で調べるとき、キャレットの所の名前の代わりに書いておくもの（p$CakeCaretName）*/
    const val CARET = "CakeCaretName"

    /** $ の後に書ける名前。type は左の値に付けたときの型、owner はそれを持つ型、field はレコードのフィールドか */
    class Member(val name: String, val type: String, val owner: String, val field: Boolean)

    /** $CARET と書いた所の、左の値のメンバー。構文エラーで読めないか、型が分からなければ null */
    @Synchronized
    fun members(text: String, name: String, baseDir: File, unsaved: Map<String, String> = emptyMap()): List<Member>? =
        run(preludeTypes(text) + text, name, baseDir, unsaved, true) { _, _, _ -> }?.caretMembers()

    /**
     * (line, column) にある名前 word の型。$word と .word は記号の位置、let はその行の let の位置を渡す。
     * param が 0 以上なら、その位置から始まる関数 { x, y | … } の param 番目の引数の型。分からなければ null
     */
    @Synchronized
    fun typeAt(text: String, name: String, baseDir: File, line: Int, column: Int, word: String, param: Int = -1, unsaved: Map<String, String> = emptyMap()): String? {
        val types = preludeTypes(text)
        return run(types + text, name, baseDir, unsaved, true) { _, _, _ -> }?.typeAt(name, line + types.count { it == '\n' }, column, word, param)
    }

    /** メンバー name を探す型。pos は型の中身（[…]、enum、trait）を書いた所で、組み込みと Java の型なら null */
    data class Owner(val name: String, val pos: SourcePos?)

    /**
     * メンバーを使っている所。(line, column) は $ か、コピー [名前: 値] の [ の位置で、コピーの name は look$bins のようになることもある。
     * owners は、型ごとに、メンバーを探す順に並べたもの
     */
    class Use(val file: String, val line: Int, val column: Int, val name: String, val owners: List<List<Owner>>)

    /** text の中で、メンバーを使っている所。型の分からない所は入れない。構文エラーがあれば null */
    @Synchronized
    fun uses(text: String, name: String, baseDir: File, unsaved: Map<String, String> = emptyMap()): List<Use>? {
        val types = preludeTypes(text)
        val added = types.count { it == '\n' }
        fun own(p: SourcePos) = if (p.file == name) p.copy(line = p.line - added) else p
        return run(types + text, name, baseDir, unsaved, true) { _, _, _ -> }?.memberUses()?.filter { it.file == name }
            ?.map { u -> Use(name, u.line - added, u.column, u.name, u.owners.map { c -> c.map { it.copy(pos = it.pos?.let(::own)) } }) }
    }

    /** prelude.cake は型検査の対象ではないので、値の型が分からないと困る関数は、使っていればその型のあるファイルを読み込んでおく */
    private fun preludeTypes(text: String): String =
        if ("readCsv" !in text || "let DataFrame" in text) ""
        else "use `dataframe`\n"

    /** いつも使える名前（組み込みの関数と型）*/
    @Synchronized
    fun builtinNames(): Set<String> = CakeRuntime(File(".")).scope.localNames().toSet()
}
