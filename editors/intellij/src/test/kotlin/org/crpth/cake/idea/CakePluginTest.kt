package org.crpth.cake.idea

import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.configurations.runConfigurationType
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiPolyVariantReference
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.crpth.cake.CakeRuntime
import org.crpth.cake.compile.CakeCheck
import java.io.File

class CakePluginTest : BasePlatformTestCase() {
    private val repository = File(System.getProperty("cake.repository"))

    override fun setUp() {
        super.setUp()
        // 標準ライブラリは、プラグインの jar の中にある
        VfsRootAccess.allowRootAccess(testRootDisposable, PathManager.getJarPathForClass(CakeRuntime::class.java)!!)
    }

    private fun sources() = listOf("cake-tests", "src/main/resources", "apps", "java-tests", "playground/examples")
        .flatMap { repository.resolve(it).walkTopDown().filter { f -> f.extension == "cake" } }

    private fun parse(text: String) = PsiFileFactory.getInstance(project).createFileFromText("a.cake", CakeFileType, text)

    fun testEverySourceKeepsItsTextAndBrackets() {
        val files = sources()
        assertTrue("${files.size}", files.size > 200)
        val bad = files.filter { !it.name.endsWith("_parseerror.cake") }.mapNotNull { f ->
            val text = f.readText().replace("\r\n", "\n")
            val file = parse(text)
            assertEquals(text, file.text)
            PsiTreeUtil.findChildOfType(file, PsiErrorElement::class.java)?.let { "${f.name}: ${it.errorDescription} (${it.textOffset})" }
        }
        assertEquals("", bad.joinToString("\n"))
    }

    fun testLibraryNamesResolve() { // 標準ライブラリの中で使う、直下の名前は、宣言か組み込みのどれかに当たる
        val builtin = CakeCheck.builtinNames()
        val missing = sources().filter { "resources" in it.path }.flatMap { f ->
            PsiTreeUtil.findChildrenOfType(parse(f.readText().replace("\r\n", "\n")), CakeReferenceElement::class.java)
                .filter { CakeScopes.position(it) == CakeScopes.Position.PLAIN && it.text !in builtin && it.text !in setOf("java", "javax", "org", "_") && it.text[0].isLowerCase() && CakeScopes.resolve(it).isEmpty() }
                .map { "${f.name}: ${it.text}" }
        }
        assertEquals(emptyList<String>(), missing.distinct())
    }

    /** <caret> の名前が指す宣言。「行の中身」で表す */
    private fun target(text: String): List<String> {
        myFixture.configureByText("main.cake", text)
        val r = myFixture.getReferenceAtCaretPositionWithAssertion() as PsiPolyVariantReference
        return r.multiResolve(false).map { r1 -> val e = r1.element!!; e.containingFile.name + ":" + e.containingFile.text.substring(0, e.textOffset).count { it == '\n' }.plus(1) + ":" + (e as CakeNamed).kind }
    }

    fun testGoToDeclaration() {
        assertEquals(listOf("main.cake:1:DECLARATION"), target("let f: { x | x }\n1 ~ <caret>f"))
        assertEquals(listOf("main.cake:2:BINDING"), target("let x: 1\nlet f: { x | <caret>x }"))
        assertEquals(listOf("main.cake:3:DECLARATION"), target("let x: 1\nlet f: { u |\n    let x: 2\n    <caret>x\n}"))
        assertEquals(listOf("main.cake:2:FIELD"), target("let Q: [b@Int]\nlet P: [a@Int] {\n    let m: { self | self$<caret>a }\n}"))
        assertEquals(listOf("main.cake:1:VARIANT"), target("let S: enum { A; B[x@Int] }\nS.<caret>B"))
        assertEquals(listOf("main.cake:1:BINDING"), target("#(1) ~ match { #(a, _rest) | a > 0 => <caret>rest; _ => #() }"))
        assertEquals(listOf("main.cake:1:DECLARATION", "main.cake:2:DECLARATION"), target("let f<Int>: { x | x }\nlet f<String>: { x | x }\n1 ~ <caret>f"))
        assertEquals(listOf("main.cake:2:DECLARATION"), target("namespace N {\n    let k: 1\n}\nN.<caret>k"))
        assertEquals(listOf("main.cake:1:FIELD"), target("let P: [a@Int]\n(1 ~ P) ~ [<caret>a: 2]"))
        assertEquals(listOf("main.cake:5:DECLARATION"), target("let P: [a@Int] {\n    let m: { self | <caret>k }\n}\nnamespace P {\n    let k: 1\n}"))
        assertEquals("dict.cake", target("#(\"a\": 1) ~ { d@<caret>Dict | d }").single().substringBefore(':'))
        assertEquals("text.cake", target("use `text`\n(\"a\", 3) ~ Text.<caret>table").single().substringBefore(':'))
    }

    fun testUse() {
        myFixture.addFileToProject("lib/a.cake", "let hi: 1")
        assertEquals(listOf("a.cake:1:DECLARATION"), target("use `lib/a`\n<caret>hi ~ outln"))
        myFixture.configureByText("main.cake", "use `lib/<caret>a`")
        assertEquals("a.cake", (myFixture.getReferenceAtCaretPositionWithAssertion().resolve() as CakeFile).name)
    }

    private fun complete(text: String): List<String> {
        myFixture.configureByText("main.cake", text)
        val items = myFixture.completeBasic()
        return items?.map { it.lookupString } ?: listOf(myFixture.editor.document.text)
    }

    fun testCompletion() {
        complete("let total: 1\nlet f: { arg | <caret> }").let { assertContainsElements(it, "total", "arg", "f", "match", "outln", "Dict") }
        complete("let P: [alpha@Int, beta@Int] { let gamma: { self | self$<caret> } }").let { assertEquals(listOf("alpha", "beta", "gamma"), it.filter { n -> n in setOf("alpha", "beta", "gamma") }.sorted()); assertDoesntContain(it, "outln") }
        assertSameElements(complete("let S: enum { A1; B1 }\nS.<caret>"), "A1", "B1")
        assertEquals("let total: 1\ntotal", complete("let total: 1\ntot<caret>").single())
    }

    /** ディスクにある main.cake として開く（型を調べるのは、ディスクにあるファイルだけ）*/
    private fun openReal(text: String) {
        val f = File(FileUtil.createTempDirectory("cake", null), "main.cake").also { it.writeText(text.replace("<caret>", "")) }
        myFixture.configureFromExistingVirtualFile(com.intellij.openapi.vfs.LocalFileSystem.getInstance().refreshAndFindFileByIoFile(f)!!)
        myFixture.editor.caretModel.moveToOffset(text.indexOf("<caret>"))
    }

    private fun completeReal(text: String): List<String> {
        openReal(text)
        myFixture.completeBasic()
        return myFixture.lookupElementStrings ?: listOf(myFixture.editor.document.text)
    }

    fun testTypedCompletion() {
        val p = "let P: [name@String, age@Int] {\n    let older@Int -> Self -> Int: { n, self | \$age + n }\n    let make: { u | (\"\", 0) ~ Self }\n}\nlet Q: [other@Int]\nlet p: (\"a\", 1) ~ P\n"
        // 左の値の型のメンバーだけが、フィールドから順に出る
        assertEquals(listOf("name", "age", "older"), completeReal(p + "p$<caret>"))
        assertEquals(p + "p\$age ~ outln", completeReal(p + "p\$ag<caret> ~ outln").single())
        // 構文エラーのある、書きかけの所
        assertEquals(listOf("name", "age", "older"), completeReal(p + "#(p) ~ for { x@P | (x$<caret>"))
        // $ だけなら self のメンバー
        assertEquals(listOf("a", "k"), completeReal("let R: [a@Int] {\n    let m: { self | $<caret> }\n    let k: { self | 1 }\n}").filter { it.length == 1 && it != "m" })
        completeReal("#(1, 2)$<caret>").let { assertTrue("$it", "size" in it && "map" in it && "name" !in it) }
        completeReal("\"a\"$<caret>").let { assertTrue("$it", "length" in it && "splitBy" in it && "wait" !in it) }
        // 次の $ の前、文の途中、<型> の前でも、全体が読める
        assertEquals(listOf("name", "age", "older"), completeReal(p + "p$<caret>\$length ~ outln"))
        assertEquals(listOf("name", "age", "older"), completeReal(p + "p$<caret>\n\"a\" ~ outln"))
        // ほかの行にも書きかけの $ がある
        assertEquals(listOf("name", "age", "older"), completeReal(p + "p$<caret>//a\np$//b"))
        assertEquals(listOf("name", "age", "older"), completeReal(p + "\"a\"$//a\np$<caret>//b\n(p$, p$)"))
        // 型が分からなければ、名前だけで探す
        completeReal(p + "let f: { x | x$<caret> }").let { assertTrue("$it", "age" in it && "other" in it) }
    }

    /** 型注釈のない self と引数の型は、本体の型と、渡した値から推測する */
    fun testGuessedCompletion() {
        val p = "let P: [name@String, age@Int] {\n    let next: { self | self ~ [age: 1] }\n}\nlet p: (\"a\", 1) ~ P\n"
        val all = listOf("name", "age", "next")
        assertEquals(all, completeReal(p + "p ~ { x | x$<caret> }"))
        assertEquals(all, completeReal(p + "let f: { n, x | x$<caret> }\n(1, p) ~ f"))
        assertEquals(all, completeReal(p + "let f: { xs | xs\$map { x | x$<caret> } }\n#(p) ~ f"))
        assertEquals(all, completeReal(p + "p\$next$<caret>"))
        assertEquals(all, completeReal(p + "let id: { x | x }\n(p ~ id)$<caret>"))
        assertEquals(listOf("k", "d"), completeReal("let T: trait {\n    let k@Self -> Int\n    let d: { self | self$<caret> }\n}"))
        assertEquals(listOf("a", "b"), completeReal("let A: [a@Int] { let b: { self | 1 } }\nlet B: [a@Int] <- A[a] {\n    impl let b: { self | super$<caret> }\n}"))
        completeReal("let df: \"a.csv\" ~ IO.readCsv\n(3 ~ df\$head)$<caret>").let { assertTrue("$it", "titles" in it && "select" in it && "name" !in it) }
        // 推測は補完と型の表示だけで使い、型エラーは出さない
        assertEquals(emptyList<String>(), check("let P: [a@Int] { let m: { self | self\$b } }\nlet f: { x | x\$zz }\n(1 ~ P) ~ f"))
    }

    private fun doc(text: String): String? {
        openReal(text)
        val leaf = myFixture.file.findElementAt(myFixture.caretOffset)
        val provider = CakeDocumentation()
        return provider.generateDoc(provider.getCustomDocumentationElement(myFixture.editor, myFixture.file, leaf, myFixture.caretOffset), leaf)
    }

    fun testTypeHint() {
        val f = "// 2 倍にする\nlet twice@Int -> Int: { n | n * 2 }\nlet g: { a@Int, b@String | a + b\$length }\n"
        doc(f + "3 ~ <caret>twice").let { assertTrue(it, "twice: Int -&gt; Int" in it!! && "2 倍にする" in it && "main.cake" in it) }
        assertTrue(doc(f + "let <caret>x: 3 ~ twice")!!.contains("x: Int"))
        assertTrue(doc(f.replace("a@Int, b@", "a@Int, <caret>b@"))!!.contains("b: String"))
        assertTrue(doc(f.replace("| a +", "| <caret>a +"))!!.contains("a: Int"))
        assertTrue(doc(f.replace("\$length", "\$<caret>length"))!!.contains("length: Int"))
        assertTrue(doc("#(1, 2)\$<caret>map { x | x * 2.0 }")!!.contains("map: "))
        // 同じ行の前やほかの行に、書きかけの $ がある
        assertTrue(doc("let n: 1\n(n\$, <caret>n) ~ outln\nn\$")!!.contains("n: Int"))
        assertNull(doc("<caret>nope ~ outln"))
    }

    private fun check(text: String) = CakeCheck.check(text, "main.cake", repository.resolve("cake-tests")).map { "${it.line}:${it.column}:${it.warning}:${it.message}" }

    fun testCheck() {
        assertEquals(emptyList<String>(), check("1 + 2 ~ outln"))
        assertEquals("2:8:false:型エラー: 1番目の引数", check("let f@Int -> Int: { x | x }\nlet y: \"a\" ~ f").single().substringBefore(": 型が"))
        assertEquals(listOf("1", "2"), check("let n@Int: \"a\"\nnope ~ outln\nn + 1 ~ outln").map { it.substringBefore(':') })
        assertTrue(check("let x: (1").single().contains("パースエラー"))
        assertTrue(check("\nuse `nai`").single().startsWith("2:1:false:use: ファイルが見つかりません"))
        assertTrue(check("let P: [a@Int] { @Eq { impl let eq: { o, self | true } } }").single().contains(":true:"))
    }

    fun testCheckFromManyThreads() {
        val text = repository.resolve("cake-tests/t209_match_patterns.cake").readText()
        val results = (1..40).toList().parallelStream().map { if (it % 4 == 0) CakeCheck.builtinNames().size.coerceAtMost(0).toString() else check(text).toString() }.toList().toSet()
        assertEquals(setOf("0", "[]"), results)
    }

    /** 実際のファイルとして開き、エディタに出る問題を調べる */
    fun testProblemsInEditor() {
        val dir = FileUtil.createTempDirectory("cake", null)
        fun open(name: String, text: String): List<String> {
            val f = File(dir, name).also { it.writeText(text) }
            val v = com.intellij.openapi.vfs.LocalFileSystem.getInstance().refreshAndFindFileByIoFile(f)!!
            myFixture.configureFromExistingVirtualFile(v)
            return myFixture.doHighlighting(HighlightSeverity.WARNING).map { "${it.severity.name}[${it.text}] ${it.description}" }
        }
        assertEquals(emptyList<String>(), open("ok.cake", "let f: { x@Int | x + 1 }\n1 ~ f ~ outln"))
        open("bad.cake", "let n@Int: \"文字\"\n").single().let { assertTrue(it, it.startsWith("ERROR[") && "型が合いません" in it) }
        open("lib.cake", "let z@Int: true")
        open("user.cake", "let a: 1\nuse `lib`\n").single().let { assertTrue(it, it.startsWith("ERROR[use `lib`] lib.cake:1:") ) }
        open("open.cake", "let f: { x |\n").let { assertTrue(it.toString(), it.isNotEmpty()) }
        open("empty.cake", "").let { assertEquals(emptyList<String>(), it) }
    }

    fun testRun() {
        val dir = FileUtil.createTempDirectory("cake 実行", null)
        val f = File(dir, "main.cake").also { it.writeText("let hello: \"こんにちは\"\nhello ~ outln\n1 / 0") }
        val v = com.intellij.openapi.vfs.LocalFileSystem.getInstance().refreshAndFindFileByIoFile(f)!!
        myFixture.configureFromExistingVirtualFile(v)
        val c = ConfigurationContext(myFixture.file).configuration!!.configuration as CakeRunConfiguration
        assertEquals("main.cake", c.name)
        c.checkConfiguration()
        val out = CapturingProcessHandler(c.commandLine()).runProcess(30_000)
        assertEquals("こんにちは", out.stdout.trim())
        assertTrue(out.stderr, out.stderr.startsWith("エラー: main.cake:3:"))
        val line = out.stderr.lines().first()
        val item = CakeErrorFilter(project, dir).applyFilter(line, line.length)!!.resultItems.single()
        assertTrue(line.substring(item.highlightStartOffset, item.highlightEndOffset).startsWith("main.cake:3:"))
        assertEquals(1, myFixture.findAllGutters().size)
        assertEquals("CakeRun", runConfigurationType<CakeRunType>().id)
    }

    fun testStructureCommentFolding() {
        myFixture.configureByText("main.cake", "let P: [a@Int] {\n    let m: { self |\n        let local: 1\n        local\n    }\n}\nlet S: enum { X; Y }<caret>")
        fun show(n: com.intellij.ide.util.treeView.smartTree.TreeElement): String = n.presentation.presentableText + n.children.joinToString(",", "(", ")") { show(it) }.removeSuffix("()")
        assertEquals("P(a@Int,m),S(X,Y)", CakeStructure.Node(myFixture.file).children.joinToString(",") { show(it) })
        myFixture.performEditorAction("CommentByLineComment")
        assertTrue(myFixture.editor.document.text.endsWith("// let S: enum { X; Y }"))
        // 括弧と引用符は、対になるものも入る
        myFixture.type("\n#(\"a")
        assertTrue(myFixture.editor.document.text.endsWith("\n#(\"a\")"))
    }
}
