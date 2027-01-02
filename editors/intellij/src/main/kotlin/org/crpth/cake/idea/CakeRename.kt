package org.crpth.cake.idea

import com.intellij.find.findUsages.FindUsagesHandler
import com.intellij.find.findUsages.FindUsagesHandlerFactory
import com.intellij.find.findUsages.FindUsagesOptions
import com.intellij.lang.cacheBuilder.DefaultWordsScanner
import com.intellij.lang.findUsages.FindUsagesProvider
import com.intellij.lang.refactoring.NamesValidator
import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Condition
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReference
import com.intellij.psi.impl.source.tree.LeafElement
import com.intellij.psi.search.LocalSearchScope
import com.intellij.psi.search.SearchScope
import com.intellij.psi.tree.TokenSet
import com.intellij.refactoring.rename.RenamePsiElementProcessor
import com.intellij.refactoring.rename.UnresolvableCollisionUsageInfo
import com.intellij.refactoring.util.CommonRefactoringUtil
import com.intellij.usageView.UsageInfo
import com.intellij.util.Processor
import org.crpth.cake.compile.CakeCheck
import org.crpth.cake.idea.CakeTypes as T

/** 使っている所の検索 */
class CakeFindUsages : FindUsagesProvider {
    override fun getWordsScanner() = DefaultWordsScanner(CakeLexer(), TokenSet.create(T.IDENT), T.COMMENTS, TokenSet.create(T.STRING, T.PATH))
    override fun canFindUsagesFor(e: PsiElement) = e is CakeNamed
    override fun getHelpId(e: PsiElement): String? = null
    override fun getType(e: PsiElement): String = when {
        e !is CakeNamed -> ""
        e.kind == T.NAMESPACE_DECLARATION -> "namespace"
        e.kind == T.VARIANT -> "バリアント"
        e.kind == T.FIELD -> "フィールド"
        e.kind == T.BINDING -> "引数"
        e is CakeDeclaration && e.isType -> "型"
        e is CakeDeclaration && e.isFunction -> "関数"
        else -> "変数"
    }
    override fun getDescriptiveName(e: PsiElement): String = (e as? CakeNamed)?.name.orEmpty()
    override fun getNodeText(e: PsiElement, useFullName: Boolean): String = (e as? CakeNamed)?.header ?: e.text
}

/** 型も見て探す。プロジェクトの外のファイルも、開いていれば探す */
class CakeFindUsagesFactory : FindUsagesHandlerFactory() {
    override fun canFindUsages(e: PsiElement) = e is CakeNamed

    override fun createFindUsagesHandler(e: PsiElement, forHighlight: Boolean) = object : FindUsagesHandler(e) {
        override fun processElementUsages(e: PsiElement, processor: Processor<in UsageInfo>, options: FindUsagesOptions): Boolean {
            val local = options.searchScope as? LocalSearchScope
            return runReadAction { CakeMembers.usages(CakeMembers.family(e as CakeNamed)).map { it.first }.filter { local?.containsRange(it.containingFile, it.textRange) != false }.map { UsageInfo(it.reference) } }
                .all { processor.process(it) }
        }
    }
}

class CakeNames : NamesValidator {
    override fun isKeyword(name: String, project: Project?) = name in T.KEYWORDS
    override fun isIdentifier(name: String, project: Project?) =
        name.isNotEmpty() && (name[0].isLetter() || name[0] == '_') && name != "_" && name.all { it.isLetterOrDigit() || it == '_' } && name !in T.KEYWORDS
}

/** 標準ライブラリの名前は変えられない */
class CakeRenameVeto : Condition<PsiElement> {
    override fun value(e: PsiElement) = e is CakeNamed && CakeMembers.inLibrary(e.containingFile as CakeFile)
}

/** 字句 leaf の名前を変える */
internal fun rename(leaf: PsiElement, name: String) { (leaf.node as LeafElement).replaceWithText(name) }

/** 名前の変更。型の分からない所は変えずに、変える前に知らせる */
class CakeRename : RenamePsiElementProcessor() {
    override fun canProcessElement(e: PsiElement) = e is CakeNamed

    override fun substituteElementToRename(e: PsiElement, editor: Editor?): PsiElement? {
        val why = refuse(e as CakeNamed) ?: return e
        CommonRefactoringUtil.showErrorHint(e.project, editor, why, "名前の変更", null)
        return null
    }

    private fun refuse(n: CakeNamed): String? {
        val family = CakeMembers.family(n)
        return when {
            family.any { CakeMembers.inLibrary(it.containingFile as CakeFile) } -> "標準ライブラリにある名前なので、変えられません: ${n.name}"
            family.all { it.node.findChildByType(T.IMPL) != null } -> "Java か組み込みの型のメンバーを実装しているので、変えられません: ${n.name}"
            family.all { it.kind == T.NAMESPACE_DECLARATION } && n.name in builtin -> "組み込みの型に足しているので、変えられません: ${n.name}"
            else -> null
        }
    }

    private val builtin by lazy { CakeCheck.builtinNames() }

    override fun prepareRenaming(e: PsiElement, newName: String, all: MutableMap<PsiElement, String>, scope: SearchScope) {
        for (n in CakeMembers.family(e as CakeNamed)) all[n] = newName
    }

    override fun findReferences(e: PsiElement, scope: SearchScope, comments: Boolean): Collection<PsiReference> {
        val family = CakeMembers.family(e as CakeNamed)
        // 1 つの所を 2 回変えないように、指している宣言の 1 つ目のものとする
        return CakeMembers.usages(family).filter { (_, r) -> r.sure && r.targets.first { it in family } === e }.map { (u, _) -> u.reference }
    }

    override fun findCollisions(e: PsiElement, newName: String, all: Map<out PsiElement, String>, result: MutableList<UsageInfo>) {
        val n = e as CakeNamed
        val family = CakeMembers.family(n)
        if (n !== family.first() && family.first() in all) return // まとめて 1 回だけ調べる
        fun conflict(at: PsiElement, message: String) {
            result += object : UnresolvableCollisionUsageInfo(at, n) { override fun getDescription() = message }
        }
        fun where(x: PsiElement) = "${x.containingFile.name}:${x.containingFile.text.substring(0, x.textOffset).count { it == '\n' } + 1}"

        val upper = newName[0].isUpperCase()
        if (n.kind == T.BINDING && (upper || newName[0] == '_')) conflict(n, "引数とパターンで受け取る名前は、小文字で始めてください")
        if ((n.kind == T.VARIANT || n is CakeDeclaration && n.isType) && !upper) conflict(n, "型とバリアントの名前は、大文字で始めてください")

        val usages = CakeMembers.usages(family)
        for ((u, r) in usages) if (!r.sure) conflict(u, "${where(u)} の ${u.text} は、左の値の型が分からないので変えません")

        for (x in CakeMembers.rivals(n, newName)) conflict(x, "同じ名前のメンバーが既にあります: $newName（${where(x)}）")
        if (CakeMembers.owner(n) == null)
            for (p in family.map { it.parent }.distinct()) for (x in CakeScopes.declared(p)) if (x.name == newName) conflict(x, "同じ名前の宣言が既にあります: $newName（${where(x)}）")
        // 変えた後の名前が、ほかの宣言を指すようになる所
        for ((u, r) in usages) if (r.sure && CakeScopes.position(u) == CakeScopes.Position.PLAIN)
            CakeScopes.plain(u).firstOrNull { it.name == newName || it in family }?.takeIf { it !in family }
                ?.let { conflict(u, "${where(u)} の ${u.text} は、変えると別の $newName（${where(it)}）を指します") }
        // 今ある newName が、変えた宣言を指すようになる所
        for (f in CakeMembers.scope(n.containingFile as CakeFile)) if (!CakeMembers.inLibrary(f) && newName in f.text)
            for (u in com.intellij.psi.util.PsiTreeUtil.findChildrenOfType(f, CakeReferenceElement::class.java))
                if (u.text == newName && CakeScopes.position(u) == CakeScopes.Position.PLAIN &&
                    CakeScopes.plain(u).firstOrNull { it.name == newName || it in family }?.let { it in family } == true)
                    conflict(u, "${where(u)} の $newName が、名前を変えた宣言を指すようになります")
    }
}
