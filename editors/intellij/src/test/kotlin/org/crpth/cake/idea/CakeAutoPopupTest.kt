package org.crpth.cake.idea

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.fixtures.CompletionAutoPopupTester

/** 打っただけで、補完の一覧が開くか */
class CakeAutoPopupTest : BasePlatformTestCase() {
    override fun runInDispatchThread() = false // 一覧は、裏で調べ終わってから開く

    private fun popup(text: String, typed: String): List<String>? {
        val tester = CompletionAutoPopupTester(myFixture)
        var names: List<String>? = null
        tester.runWithAutoPopupEnabled {
            myFixture.configureByText("main.cake", text)
            tester.typeWithPauses(typed)
            names = tester.lookup?.items?.map { it.lookupString }
        }
        return names
    }

    fun testDollarOpensList() {
        val p = "let P: [alpha@Int, beta@Int]\nlet p: (1, 2) ~ P\n"
        popup(p + "p<caret>", "$").let { assertTrue("$it", it != null && "alpha" in it && "beta" in it) }
        assertEquals(listOf("alpha"), popup(p + "p<caret>", "\$al"))
        assertEquals(listOf("alpha", "beta"), popup(p + "\"a\"$//here\np<caret>//here", "$")?.take(2))
        assertNull(popup("// p<caret>", "$"))
        assertNull(popup("\"p<caret>\"", "$"))
    }
}
