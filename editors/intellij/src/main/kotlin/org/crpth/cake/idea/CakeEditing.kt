package org.crpth.cake.idea

import com.intellij.codeInsight.AutoPopupController
import com.intellij.codeInsight.completion.CompletionContributor
import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.PrioritizedLookupElement
import com.intellij.codeInsight.editorActions.SimpleTokenSetQuoteHandler
import com.intellij.codeInsight.editorActions.TypedHandlerDelegate
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.icons.AllIcons
import com.intellij.ide.structureView.StructureViewBuilder
import com.intellij.ide.structureView.StructureViewModel
import com.intellij.ide.structureView.StructureViewModelBase
import com.intellij.ide.structureView.StructureViewTreeElement
import com.intellij.ide.structureView.TreeBasedStructureViewBuilder
import com.intellij.ide.util.treeView.smartTree.TreeElement
import com.intellij.lang.ASTNode
import com.intellij.lang.BracePair
import com.intellij.lang.Commenter
import com.intellij.lang.PairedBraceMatcher
import com.intellij.lang.PsiStructureViewFactory
import com.intellij.lang.folding.FoldingBuilderEx
import com.intellij.lang.folding.FoldingDescriptor
import com.intellij.navigation.ItemPresentation
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Condition
import com.intellij.pom.Navigatable
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.tree.IElementType
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import org.crpth.cake.compile.CakeCheck
import org.crpth.cake.idea.CakeTypes as T

class CakeCommenter : Commenter {
    override fun getLineCommentPrefix() = "// "
    override fun getBlockCommentPrefix(): String? = null
    override fun getBlockCommentSuffix(): String? = null
    override fun getCommentedBlockCommentPrefix(): String? = null
    override fun getCommentedBlockCommentSuffix(): String? = null
}

class CakeBraceMatcher : PairedBraceMatcher {
    override fun getPairs() = arrayOf(
        BracePair(T.LBRACE, T.RBRACE, true), BracePair(T.LPAREN, T.RPAREN, false),
        BracePair(T.LBRACKET, T.RBRACKET, false), BracePair(T.LMATRIX, T.RMATRIX, false),
    )
    override fun isPairedBracesAllowedBeforeType(left: IElementType, next: IElementType?) = true
    override fun getCodeConstructStart(file: PsiFile?, offset: Int) = offset
}

class CakeQuoteHandler : SimpleTokenSetQuoteHandler(T.STRING, T.PATH)

/** 名前の変更は、型を見ずに書き換えると別のものまで変わるので、まだ使えないようにする */
class CakeRenameVeto : Condition<PsiElement> {
    override fun value(e: PsiElement) = e is CakeNamed
}

class CakeFolding : FoldingBuilderEx(), DumbAware {
    override fun buildFoldRegions(root: PsiElement, document: Document, quick: Boolean): Array<FoldingDescriptor> =
        PsiTreeUtil.collectElements(root) { it.elementType == T.BLOCK && it.lastChild.elementType == T.RBRACE && '\n' in it.text }
            .map { FoldingDescriptor(it.node, it.textRange) }.toTypedArray()

    override fun getPlaceholderText(node: ASTNode) = "{…}"
    override fun isCollapsedByDefault(node: ASTNode) = false
}

/** ファイルの構造。型と namespace は中のメンバーも出し、関数の中の変数は出さない */
class CakeStructure : PsiStructureViewFactory {
    override fun getStructureViewBuilder(file: PsiFile): StructureViewBuilder? = (file as? CakeFile)?.let {
        object : TreeBasedStructureViewBuilder() {
            override fun createStructureViewModel(editor: Editor?): StructureViewModel =
                StructureViewModelBase(it, editor, Node(it)).withSuitableClasses(CakeFile::class.java, CakeNamed::class.java)
        }
    }

    class Node(private val e: PsiElement) : StructureViewTreeElement, Navigatable by (e as Navigatable) {
        override fun getValue() = e
        override fun getPresentation(): ItemPresentation = (e as com.intellij.navigation.NavigationItem).presentation!!
        override fun getChildren(): Array<TreeElement> =
            (if (e is CakeFile) CakeScopes.declared(e) else CakeScopes.membersOf(e as CakeNamed)).map(::Node).toTypedArray()
    }
}

/** $ を打ったら、すぐに補完の一覧を出す（. と文字は、IDE がもともと出す）*/
class CakeAutoPopup : TypedHandlerDelegate() {
    override fun checkAutoPopup(c: Char, project: Project, editor: Editor, file: PsiFile): Result {
        if (c != '$' || file !is CakeFile) return Result.CONTINUE
        AutoPopupController.getInstance(project).scheduleAutoPopup(editor)
        return Result.STOP
    }
}

/** 名前の補完。$ の後には左の値の型のメンバーを（型が分からなければ、名前だけで探したものを）、. の後にはメンバーを、ほかの所では使える名前とキーワードを出す */
class CakeCompletion : CompletionContributor() {
    override fun fillCompletionVariants(parameters: CompletionParameters, result: CompletionResultSet) {
        val leaf = parameters.position
        if (leaf.elementType != T.IDENT) return
        val file = parameters.originalFile as? CakeFile ?: return
        val e = leaf.parent as? CakeReferenceElement ?: return
        val seen = HashSet<String>()
        fun add(n: CakeNamed) {
            val name = n.name?.takeIf { it != DUMMY && it !in listOf("", "_") } ?: return
            if (!seen.add(name)) return
            var item = LookupElementBuilder.create(name).withIcon(n.icon).withTypeText(n.containingFile.name.takeIf { n.containingFile.name != file.name }, true)
            if (n is CakeDeclaration || n.kind == T.FIELD) item = item.withTailText(n.header.removePrefix(name).replace(Regex("\\s+"), " "), true)
            result.addElement(item)
        }
        when (CakeScopes.position(e)) {
            CakeScopes.Position.MEMBER -> CakeTyped.members(file, parameters.offset)?.let { members ->
                members.forEachIndexed { i, m ->
                    val icon = if (m.field) AllIcons.Nodes.Field else AllIcons.Nodes.Method
                    val item = LookupElementBuilder.create(m.name).withIcon(icon).withTailText("  " + m.type, true).withTypeText(m.owner, true).withBoldness(m.field)
                    // フィールドと、その型で宣言したものを先に、Java から来たものを後に出す
                    result.addElement(PrioritizedLookupElement.withPriority(item, (members.size - i).toDouble()))
                }
            } ?: run { CakeScopes.receiver(e).forEach(::add); CakeScopes.members(file).forEach(::add) }
            CakeScopes.Position.QUALIFIED -> CakeScopes.qualified(e).forEach(::add)
            else -> {
                CakeScopes.plain(e).forEach(::add)
                for (n in BUILTINS) if (seen.add(n)) result.addElement(LookupElementBuilder.create(n).withIcon(if (n[0].isUpperCase()) AllIcons.Nodes.Class else AllIcons.Nodes.Function).withTypeText("組み込み", true))
                for (k in T.KEYWORDS.keys) result.addElement(LookupElementBuilder.create(k).bold())
            }
        }
    }

    private companion object {
        const val DUMMY = "IntellijIdeaRulezzz"
        val BUILTINS by lazy { CakeCheck.builtinNames().filter { it[0].isLetter() }.sorted() }
    }
}
