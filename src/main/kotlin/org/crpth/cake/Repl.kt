package org.crpth.cake

import org.crpth.cake.compile.CakeLinker
import org.crpth.cake.compile.CakeTypeChecker
import org.crpth.cake.compile.FileSourceSet
import org.crpth.cake.compile.ProgramAst
import org.crpth.cake.compile.SourceUnit
import org.crpth.cake.compile.StringSourceSet
import org.crpth.cake.compile.Ty
import org.crpth.cake.compile.showTy
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.node.*
import java.io.File

/**
 * 対話モード（cake とだけ打つと始まる）。入力ごとに型検査をしてから、インタプリタで実行する。
 * read … プロンプトを出して 1 行読む（入力の終わりなら null）、write … 出力
 *
 * 宣言し直した名前は、前のものを隠す。前のものを使っている関数は、前のものを使い続けるので、検査した型が後から合わなくなることはない。
 * エラーで止まったときは、止まった文より前の宣言だけが残る。
 */
class Repl(private val baseDir: File, private val read: (String) -> String?, private val write: (String) -> Unit) {

    private lateinit var rt: CakeRuntime
    private lateinit var builtins: Set<String>
    private var scope = Scope()                         // 今ある宣言
    private var checker: CakeTypeChecker? = null        // null なら、accepted から作り直す
    private val accepted = ArrayList<ProgramAst>()      // 実行し終えた入力
    private var imports = Imports()
    private var count = 0

    private var lineStart = true
    private fun print(s: String) {
        if (s.isEmpty()) return
        write(s)
        lineStart = s.endsWith("\n")
    }
    private fun line(s: String) {
        if (!lineStart) print("\n")
        print(s + "\n")
    }

    /** 実行中か（Ctrl+C で、対話モードを終えずに計算だけを止めるため）*/
    @Volatile var running = false
        private set
    @Volatile private var stopping = false
    /** 実行中の計算を止める。もう止めようとしているか、実行中でなければ false */
    fun stop(): Boolean = (running && !stopping).also { if (it) stopping = true }

    private fun reset() {
        rt = CakeRuntime(baseDir)
        rt.output = ::print
        rt.input = { read("") ?: throw StopSignal("入力が終わりました") }
        rt.watch = CallWatch { if (stopping) throw StopSignal(STOPPED) }
        builtins = rt.rootScope.localNames().toSet()
        scope = Scope(rt.rootScope)
        checker = null
        accepted.clear()
        imports = Imports()
    }

    fun run() {
        reset()
        while (true) {
            val text = input() ?: break
            val s = text.trim()
            when {
                s.isEmpty() -> {}
                s in setOf(":quit", ":q", ":exit") -> return
                s in setOf(":help", ":h", ":?") -> line(HELP)
                s == ":reset" -> { reset(); line("宣言をすべて消しました") }
                s == ":type" || s == ":t" -> line("使い方: :type 式")
                s.startsWith(":type ") || s.startsWith(":t ") -> guarded { line(typeOf(s.substringAfter(' '))) }
                s.startsWith(":") -> line("不明なコマンドです: ${s.substringBefore(' ')}（:help で一覧を表示します）")
                else -> guarded { eval(text) }
            }
            if (!lineStart) print("\n")
        }
    }

    /** 1 回分の入力。括弧や文が途中なら続きの行も読む。空の行を 2 つ続けると、途中でも終える */
    private fun input(): String? {
        var text = read("cake> ") ?: return null
        if (text.trimStart().let { it.startsWith(":") || it.isEmpty() }) return text
        while (unfinished(text) && !text.endsWith("\n\n")) text += "\n" + (read("  ... ") ?: break)
        return text
    }

    /** 構文エラーの場所が、入力の終わりか */
    private fun unfinished(text: String): Boolean {
        val pos = try {
            CakeParser(text, "入力", UseReader.files(baseDir), imports).parse()
            return false
        } catch (e: CakeError) {
            e.trace.firstOrNull() ?: return false
        }
        var at = 0
        repeat(pos.line - 1) { at = text.indexOf('\n', at) + 1 }
        return text.substring((at + pos.col - 1).coerceIn(0, text.length)).isBlank()
    }

    private fun parse(text: String): Pair<ProgramAst, Imports> {
        val name = "入力${count + 1}"
        val next = Imports(imports)
        return CakeLinker.collect(StringSourceSet(name, text, baseDir), next).also { count++ } to next
    }

    private fun checker(): CakeTypeChecker = checker ?: CakeTypeChecker(builtins, rt).also { c ->
        rt.warnings = false
        for (p in accepted) c.checkMore(p)
        checker = c
    }

    private fun check(p: ProgramAst): Ty {
        val c = checker()
        checker = null // エラーがあれば、作り直す
        rt.warnings = true
        return c.checkMore(p).also { checker = c }
    }

    private fun typeOf(text: String): String {
        val (p, _) = parse(text)
        return showTy(check(p)).also { checker = null }
    }

    private fun eval(text: String) {
        val (p, next) = parse(text)
        check(p)
        val types = checker!!
        rt.warnings = false // 型検査で出している
        val children = p.files[0].ast.children
        val before = scope
        scope = nextScope(children)
        rt.scope = scope
        var done = 0
        try {
            for (n in children) {
                val v = n.evalAt(rt)
                if (CakeSession.isShown(n, v) && v !== rt.out) line(show(v, types.nodeTypes[n]))
                done++
            }
            accepted += p
            imports = next
        } catch (e: Throwable) {
            // 実行し終えた文の宣言だけを残す
            val f = p.files[0]
            val rest = ProgramAst(listOf(SourceUnit(f.key, f.display, f.text, NodeBlock(children.take(done)).also { it.pos = f.ast.pos })) + p.files.drop(1),
                p.nodes, p.index, p.useTarget, p.uses, p.declared)
            checker = null
            accepted += rest
            val kept = checker().declaredNames()
            val s = Scope(rt.rootScope)
            for (n in kept) (scope.findLocal(n) ?: before.findLocal(n))?.let { s.adopt(n, it) }
            scope = s
            throw e
        }
    }

    /** 今ある宣言を写した、次の入力のスコープ。宣言し直す名前は、宣言するまで前のものが見えるように、外側に置く */
    private fun nextScope(children: List<INode>): Scope {
        val plain = declared(children)
        val outer = Scope(rt.rootScope)
        val s = Scope(outer)
        for (n in scope.localNames()) (if (n in plain) outer else s).adopt(n, scope.findLocal(n)!!)
        rt.scope = scope
        for (d in children) if (d is NodeVarDecl && d.typeArgs.isNotEmpty()) {
            val old = s.findLocal(d.name) ?: continue
            val key = try { evalTypeArgs(d.typeArgs, rt) } catch (_: Exception) { null } // 同じ入力の中で宣言する型なら、重ならない
            s.remove(d.name)
            if (old !is VariableOverloaded) outer.adopt(d.name, old)
            else old.without(key)?.let { s.adopt(d.name, it) }
        }
        for (d in children) if (d is NodeNamespace && d.name !in NodeNamespace.BUILTIN && s.findLocal(d.name) == null && d.name !in plain)
            rt.rootScope.findLocal(d.name)?.let { s.adopt(d.name, it) }
        return s
    }

    private fun show(v: Any, t: Ty?): String = when {
        v is ISeq -> v.asSequence().take(MAX_ITEMS + 1).toList().let { xs -> if (xs.size <= MAX_ITEMS) v.toString() else xs.dropLast(1).joinToString(", ", "[", ", …]") }
        v is CakeFunction && v !is CakeObject -> "（" + (if (t == null) "関数" else showTy(t)) + "）"
        else -> v.toString()
    }

    private inline fun guarded(body: () -> Unit) {
        stopping = false
        running = true
        try {
            body()
        } catch (e: CakeError) {
            line(if (stopping) STOPPED else e.report())
        } catch (_: StackOverflowError) {
            line("エラー: 再帰が深すぎます")
        } catch (e: Exception) {
            line(if (stopping) STOPPED else "エラー: " + (e.message ?: e.toString()))
        } finally {
            running = false
        }
    }

    companion object {
        private const val MAX_ITEMS = 1000
        private const val STOPPED = "計算を止めました"
        private val HELP = """
            式を打つと値を、宣言を打つと次の入力から使えるようにします。括弧が閉じるまで、続きの行を読みます。
              :type 式   式を実行せずに、型を表示する
              :reset     宣言をすべて消す
              :help      この説明
              :quit      終わる
        """.trimIndent()

        /** 入力の直下で宣言する名前（オーバーロードと namespace は、前のものに足すので除く）*/
        fun declared(children: List<INode>): Set<String> = children.flatMap { n ->
            when (n) {
                is NodeVarDecl -> if (n.typeArgs.isEmpty()) listOf(n.name) else emptyList()
                is NodeDestructure -> n.names.map { it.removePrefix("_") }
                is NodePatternDecl -> n.pattern.names()
                else -> emptyList()
            }
        }.toSet()

        /** 端末か、標準入力から読む */
        fun start() {
            val console = System.console()?.takeIf { it.isTerminal }
            val stdin = if (console != null) null else
                System.`in`.bufferedReader(charset(System.getProperty("stdin.encoding") ?: System.getProperty("native.encoding") ?: "UTF-8"))
            lateinit var repl: Repl
            // 1 度目の Ctrl+C は計算だけを止める。止まらなければ 2 度目で終わる。端末から読むたびに元に戻されるので、読むたびに設定する
            fun watchInterrupt() {
                sun.misc.Signal.handle(sun.misc.Signal("INT")) { if (!repl.stop()) Runtime.getRuntime().halt(130) }
            }
            repl = Repl(File(".").absoluteFile.normalize(), { prompt ->
                System.out.flush()
                if (console != null) try { console.readLine("%s", prompt) } catch (e: RuntimeException) {
                    // 入力を待っているときの Ctrl+C（Java の中のクラスなので、名前で見分ける）
                    if (e.javaClass.simpleName == "UserInterruptException") null else throw e
                } finally { watchInterrupt() } else stdin!!.readLine()
            }, { kotlin.io.print(it) })
            if (console != null) {
                println("Cake ${version()}（:help で使い方、:quit で終わります）")
            }
            repl.run()
        }

        fun version(): String = CakeRuntime::class.java.`package`?.implementationVersion ?: "（開発版）"
    }
}
