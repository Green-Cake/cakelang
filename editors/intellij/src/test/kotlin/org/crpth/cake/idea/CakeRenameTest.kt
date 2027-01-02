package org.crpth.cake.idea

import com.intellij.openapi.application.PathManager
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.refactoring.BaseRefactoringProcessor.ConflictsInTestsException
import com.intellij.refactoring.util.CommonRefactoringUtil.RefactoringErrorHintException
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.crpth.cake.CakeRuntime
import org.crpth.cake.compile.CakeCheck
import java.io.File

/** 名前の変更と、使っている所の検索 */
class CakeRenameTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        VfsRootAccess.allowRootAccess(testRootDisposable, PathManager.getJarPathForClass(CakeRuntime::class.java)!!)
    }

    private lateinit var dir: File

    /** 型を調べられるように、ディスクに書いて開く */
    private fun open(text: String, vararg others: Pair<String, String>) {
        dir = FileUtil.createTempDirectory("cake", null)
        for ((n, t) in others) File(dir, n).writeText(t)
        val f = File(dir, "main.cake").also { it.writeText(text.replace("<caret>", "")) }
        myFixture.configureFromExistingVirtualFile(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(f)!!)
        myFixture.editor.caretModel.moveToOffset(text.indexOf("<caret>"))
    }

    /** caret の名前を z か Z に変えた結果。変えた後も型エラーがないことを確かめる */
    private fun rename(text: String, to: String = "z", vararg others: Pair<String, String>): String {
        open(text, *others)
        myFixture.renameElementAtCaret(to)
        PsiDocumentManager.getInstance(project).commitAllDocuments()
        val after = myFixture.file.text
        if (others.isEmpty()) assertEquals(after, emptyList<String>(), CakeCheck.check(after, "main.cake", dir).map { it.message })
        return after
    }

    private fun conflicts(text: String, to: String): List<String> {
        open(text)
        try { myFixture.renameElementAtCaret(to) } catch (e: ConflictsInTestsException) { return e.messages.toList() }
        return emptyList()
    }

    fun testOnlyTheMemberOfThatType() {
        val p = "let P: [x@Int, y@Int] {\n    let sum: { self | \$x + self\$x }\n}\nlet Q: [x@Int]\nlet p: (1, 2) ~ P\nlet q: 1 ~ Q\n"
        val use = "(p\$x + q\$x) ~ outln\n(p ~ [x: 3])\$x ~ outln\n(q ~ [x: 3])\$x ~ outln\nlet f: { v | v\$x }\n(p ~ f) ~ outln"
        val want = (p + use).replace("P: [x@", "P: [z@").replace("\$x + self\$x", "\$z + self\$z").replace("p\$x", "p\$z").replace("(p ~ [x: 3])\$x", "(p ~ [z: 3])\$z").replace("v\$x", "v\$z")
        assertEquals(want, rename((p + use).replace("P: [x@", "P: [<caret>x@")))
        assertEquals(want, rename((p + use).replace("(p\$x", "(p\$<caret>x"))) // 使っている所からも
    }

    fun testTraitAndInheritance() {
        val t = "let T: trait {\n    let m@Self -> Int\n}\nlet U: [a@Int] {\n    @T { impl let m: { self | \$a } }\n}\n" +
            "let V: [a@Int, b@Int] <- U[a] {\n    impl let m: { self | super\$m + \$b }\n}\nlet W: [m@Int]\nlet g: { t@T | t\$m }\n((1, 2) ~ V)\$m ~ outln\n(1 ~ W)\$m ~ outln\n((1 ~ U) ~ g) ~ outln"
        val want = t.replace(Regex("""(let |\$)m\b"""), "$1z").replace("(1 ~ W)\$z", "(1 ~ W)\$m")
        assertEquals(want, rename(t.replace("    let m@", "    let <caret>m@")))
        assertEquals(want, rename(t.replace("V)\$m", "V)\$<caret>m")))
        // 親のメソッドで trait を実装する
        val h = "let T: trait {\n    let m@Self -> Int\n}\nlet U: [a@Int] { let m: { self | 1 } }\nlet V: [a@Int] <- U[a] {\n    @T { }\n}\n(1 ~ V)\$m ~ outln"
        assertEquals(h.replace(Regex("""\bm\b"""), "z"), rename(h.replace("[a@Int] { let m", "[a@Int] { let <caret>m")))
        val g = "let T<A!, B!>: trait { let a@A! }\nlet P: [impl<T<Int, String>> a@Int]\n(1 ~ P)\$a ~ outln"
        assertEquals(g.replace(Regex("""\ba\b"""), "z"), rename(g.replace("\$a", "\$<caret>a")))
        // 親と共有するフィールド
        assertEquals(t.replace(Regex("""\ba\b(?=@|]|\s})"""), "z").replace("U[a", "U[z"), rename(t.replace("U: [a", "U: [<caret>a")))
        val f = "let S: trait { let name@Self -> String }\nlet P: [impl<S> name@String]\nlet h: { s@S | s\$name }\n((\"a\" ~ P) ~ h) ~ outln"
        assertEquals(f.replace("name", "z"), rename(f.replace("> name", "> <caret>name")))
        assertEquals(f.replace(Regex("""\bS\b"""), "Z"), rename(f.replace("let S", "let <caret>S"), "Z"))
    }

    fun testEnumAndPatterns() {
        val e = "let E: enum {\n    A[n@Int]\n    B\n    let k: { self | self ~ match { A[v] => v; B => 0 } }\n}\nlet F: enum { A[q@Int]; C }\n" +
            "let g: { e@E | e ~ match { A[n: w] | w > 1 => w; B => 1; _ => 2 } }\n((1 ~ E.A) ~ g) ~ outln\n(1 ~ F.A) ~ match { A[q] => q; C => 1 } ~ outln\n(1 ~ E.A)\$k ~ outln"
        assertEquals(e.replace("    A[n", "    Z[n").replace("{ A[v]", "{ Z[v]").replace("A[n: w]", "Z[n: w]").replace("E.A", "E.Z"), rename(e.replace("    A[n", "    <caret>A[n"), "Z"))
        assertEquals(e.replace("n@Int", "z@Int").replace("n: w", "z: w"), rename(e.replace("A[n@", "A[<caret>n@")))
        assertEquals(e.replace(Regex("""\bw\b"""), "z"), rename(e.replace("n: w]", "n: <caret>w]")))
        assertEquals("#(1, 2) ~ match { #(a, _z) => z\$size; _ => 0 } ~ outln", rename("#(1, 2) ~ match { #(a, _<caret>rest) => rest\$size; _ => 0 } ~ outln"))
        val m = "use `matrix`\n[| 1, 2; 3, 4 |] ~ match { [| n x n |] => n; [| r x c |] => r } ~ outln"
        assertEquals(m.replace(Regex("""\bn\b"""), "z"), rename(m.replace("| n x", "| <caret>n x")))
        assertEquals(m.replace("x c", "x z"), rename(m.replace("x c", "x <caret>c")))
        val v = "let E: enum {\n    A[n@Int] { let k: { n } }\n}\n(1 ~ E.A)\$k ~ outln"
        assertEquals(v.replace(Regex("""\bn\b"""), "z"), rename(v.replace("n@", "<caret>n@")))
        val c = "let In: [k@Int]\nlet P: [i@In]\n(1 ~ In ~ P) ~ [i\$k: 3] ~ outln"
        assertEquals(c.replace("k", "z"), rename(c.replace("k@", "<caret>k@")))
        assertEquals(c.replace("i@", "z@").replace("i\$", "z\$"), rename(c.replace("i@", "<caret>i@")))
    }

    fun testNamesInScope() {
        val s = "let x: 1\nlet f: { x | x + 1 }\nlet g: { u | x }\n(x ~ f) ~ outln"
        assertEquals("let z: 1\nlet f: { x | x + 1 }\nlet g: { u | z }\n(z ~ f) ~ outln", rename(s.replace("let x", "let <caret>x")))
        assertEquals(s.replace("{ x | x", "{ z | z"), rename(s.replace("{ x", "{ <caret>x")))
        val b = "let m: { x | 1 }\nlet f: { m | (0 ~ m!) + m }\n(2 ~ f) ~ outln"
        assertEquals("let z: { x | 1 }\nlet f: { m | (0 ~ z!) + m }\n(2 ~ f) ~ outln", rename(b.replace("let m", "let <caret>m")))
        // オーバーロード、型と同じ名前の namespace、Self、型引数
        val o = "let f<Int>: { x | x }\nlet f<String>: { x | x }\n(1 ~ f) ~ outln"
        assertEquals(o.replace(Regex("""\bf\b"""), "z"), rename(o.replace("~ f", "~ <caret>f")))
        val n = "let P: [a@Int]\nnamespace P {\n    let k: 1\n    let m: { u | Self.k }\n}\nlet id@P! -> P!: { p | p }\n(P.k + (1 ~ P)\$a) ~ outln"
        assertEquals(n.replace(Regex("""\bP\b(?!!)"""), "Z"), rename(n.replace("let P", "let <caret>P"), "Z"))
        assertEquals(n.replace(Regex("""\bk\b"""), "z"), rename(n.replace("P.k", "P.<caret>k")))
    }

    fun testOtherFiles() {
        val lib = "let R: [n@Int] {\n    let twice: { self | \$n * 2 }\n}\nlet make: { n | n ~ R }"
        rename("use `lib`\n(3 ~ make)\$<caret>twice ~ outln\n((4 ~ R) ~ [n: 5])\$n ~ outln", "z", "lib.cake" to lib).let { assertTrue(it, "\$z ~" in it) }
        val f = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(File(dir, "lib.cake"))!!
        fun text() = com.intellij.openapi.fileEditor.FileDocumentManager.getInstance().getDocument(f)!!.text
        assertEquals(lib.replace("twice", "z"), text())
        // 宣言のあるファイルから変えると、use しているプロジェクトのファイルも変わる
        val user = myFixture.addFileToProject("user.cake", "use `part`\n1 ~ hi")
        myFixture.configureByText("part.cake", "let <caret>hi: { x | x }")
        myFixture.renameElementAtCaret("z")
        assertEquals("use `part`\n1 ~ z", user.text)
        // ファイルの名前
        myFixture.renameElement(myFixture.file, "piece.cake")
        assertEquals("use `piece`\n1 ~ z", user.text)
    }

    /** メニューや Shift+F6 から選べるか */
    fun testFromMenu() {
        open("let <caret>a: 1\na ~ outln")
        myFixture.renameElementAtCaretUsingHandler("z")
        assertEquals("let z: 1\nz ~ outln", myFixture.file.text)
    }

    fun testConflicts() {
        fun has(part: String, text: String, to: String = "z") = conflicts(text, to).let { assertTrue("$it", it.any { m -> part in m }) }
        has("既にあります", "let <caret>a: 1\nlet z: 2")
        has("既にあります", "let P: [<caret>a@Int, z@Int]")
        has("別の z", "let <caret>a: 1\nlet f: { z | a + z }")
        has("指すようになります", "let z: 1\nlet f: { <caret>a | a + z }")
        has("型が分からない", "let P: [<caret>a@Int]\nlet f: { x | x\$a }")
        has("小文字", "let f: { <caret>a | a }", "Z")
        has("大文字", "let <caret>P: [a@Int]", "p")
    }

    private fun refused(text: String): Boolean {
        open(text)
        return try { myFixture.renameElementAtCaret("z"); false } catch (_: RefactoringErrorHintException) { true }
    }

    fun testRefused() {
        assertTrue(refused("let P: [a@Int] {\n    @Runnable { impl let <caret>run: { self | unit } }\n}"))
        assertTrue(refused("let P: [a@Int] {\n    @Add { impl let <caret>add: { o, self | self } }\n}"))
        assertTrue(refused("use `text`\n(\"a\", 3) ~ Text.<caret>table"))
        assertTrue(refused("namespace <caret>String { let k: 1 }"))
        assertFalse(CakeNames().isIdentifier("let", project))
        assertFalse(CakeNames().isIdentifier("a b", project))
    }

    private fun usages(text: String): List<Int> {
        open(text)
        val e: PsiElement = myFixture.elementAtCaret
        return myFixture.findUsages(e).map { u -> myFixture.file.text.substring(0, u.element!!.textOffset).count { it == '\n' } + 1 }.sorted()
    }

    fun testFindUsages() {
        val p = "let T: trait { let m@Self -> Int }\nlet P: [x@Int] { @T { impl let m: { self | \$x } } }\nlet Q: [x@Int]\nlet p: 1 ~ P\nlet q: 1 ~ Q\np\$x ~ outln\nq\$x ~ outln\np\$m ~ outln\nlet f: { t@T | t\$m }\nlet g: { u | u\$x }"
        assertEquals(listOf(2, 6, 10), usages(p.replace("P: [x", "P: [<caret>x"))) // 型の分からない 10 行目も出す
        assertEquals(listOf(8, 9), usages(p.replace("let m@", "let <caret>m@")))
        assertEquals(listOf(8, 9), usages(p.replace("impl let m", "impl let <caret>m")))
        assertEquals(listOf(4), usages(p.replace("let P", "let <caret>P")))
    }
}
