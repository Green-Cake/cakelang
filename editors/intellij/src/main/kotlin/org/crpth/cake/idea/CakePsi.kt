package org.crpth.cake.idea

import com.intellij.extapi.psi.ASTWrapperPsiElement
import com.intellij.lang.ASTNode
import com.intellij.lang.ParserDefinition
import com.intellij.navigation.ItemPresentation
import com.intellij.openapi.project.Project
import com.intellij.psi.FileViewProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiNameIdentifierOwner
import com.intellij.psi.PsiReference
import com.intellij.psi.search.LocalSearchScope
import com.intellij.psi.search.SearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.intellij.util.IncorrectOperationException
import com.intellij.icons.AllIcons
import javax.swing.Icon
import org.crpth.cake.idea.CakeTypes as T

class CakeParserDefinition : ParserDefinition {
    override fun createLexer(project: Project?) = CakeLexer()
    override fun createParser(project: Project?) = CakePsiParser()
    override fun getFileNodeType() = T.FILE
    override fun getCommentTokens() = T.COMMENTS
    override fun getStringLiteralElements() = T.STRINGS
    override fun createFile(viewProvider: FileViewProvider) = CakeFile(viewProvider)
    override fun createElement(node: ASTNode): PsiElement = when (node.elementType) {
        T.DECLARATION -> CakeDeclaration(node)
        T.NAMESPACE_DECLARATION, T.VARIANT, T.FIELD, T.BINDING -> CakeNamed(node)
        T.REFERENCE -> CakeReferenceElement(node)
        T.USE_STATEMENT -> CakeUse(node)
        else -> CakeElement(node)
    }
}

open class CakeElement(node: ASTNode) : ASTWrapperPsiElement(node)

/** 名前を宣言するもの */
open class CakeNamed(node: ASTNode) : CakeElement(node), PsiNameIdentifierOwner {
    val kind get() = node.elementType

    override fun getNameIdentifier(): PsiElement? = when (kind) {
        T.NAMESPACE_DECLARATION -> node.getChildren(null).takeWhile { it.elementType != T.BLOCK }.lastOrNull { it.elementType == T.IDENT }?.psi
        else -> node.findChildByType(T.IDENT)?.psi
    }

    /** 残りを受け取る _rest の名前は rest */
    override fun getName(): String? = nameIdentifier?.text?.let { if (kind == T.BINDING) it.removePrefix("_") else it }
    override fun setName(name: String): PsiElement {
        val leaf = nameIdentifier ?: throw IncorrectOperationException("名前がありません")
        rename(leaf, if (kind == T.BINDING && leaf.text.startsWith("_")) "_$name" else name)
        return this
    }

    /** ブロックの中の名前は、そのファイルだけで使う */
    override fun getUseScope(): SearchScope =
        if (kind == T.BINDING && parent !is CakeFile || parent.elementType == T.BLOCK && CakeMembers.owner(this) == null) LocalSearchScope(containingFile) else super.getUseScope()
    override fun getTextOffset() = nameIdentifier?.textOffset ?: super.getTextOffset()

    /** 名前の後の値や本体を除いた部分 */
    open val header: String get() = text

    open val icon: Icon get() = when (kind) {
        T.NAMESPACE_DECLARATION -> AllIcons.Nodes.Package
        T.VARIANT -> AllIcons.Nodes.Enum
        T.FIELD -> AllIcons.Nodes.Field
        T.BINDING -> AllIcons.Nodes.Parameter
        else -> AllIcons.Nodes.Variable
    }

    override fun getPresentation() = object : ItemPresentation {
        override fun getPresentableText() = when (kind) {
            T.NAMESPACE_DECLARATION -> name
            else -> header.replace(Regex("\\s+"), " ")
        }
        override fun getLocationString() = containingFile.name
        override fun getIcon(unused: Boolean) = icon
    }
}

/** let 名前: 値 */
class CakeDeclaration(node: ASTNode) : CakeNamed(node) {
    private val colon get() = node.findChildByType(T.COLON)
    val value: List<PsiElement> get() = generateSequence(colon?.treeNext) { it.treeNext }.map { it.psi }.filter { !it.text.isBlank() }.toList()
    private val valueType get() = value.firstOrNull().elementType
    val isEnum get() = valueType == T.ENUM
    val isTrait get() = valueType == T.TRAIT
    /** [a@Int, …] か [] <- 親 */
    val isRecord get() = value.firstOrNull()?.let { it.elementType == T.GROUP && it.firstChild.elementType == T.LBRACKET && (it.children.any { c -> c.node.elementType == T.FIELD } || it.children.isEmpty()) } == true
    val isType get() = isEnum || isTrait || isRecord
    val isFunction get() = valueType == T.BLOCK || valueType == T.MATCH
    val fields: List<CakeNamed> get() = if (isRecord) PsiTreeUtil.getChildrenOfTypeAsList(value.first(), CakeNamed::class.java) else emptyList()
    val isMutable get() = node.findChildByType(T.VAR) != null

    override val header: String get() = containingFile.text.substring(nameIdentifier?.textOffset ?: textOffset, colon?.startOffset ?: textRange.endOffset).trim()

    override val icon: Icon get() = when {
        isEnum -> AllIcons.Nodes.Enum
        isTrait -> AllIcons.Nodes.Interface
        isRecord -> AllIcons.Nodes.Record
        isFunction -> if (parent is CakeFile) AllIcons.Nodes.Function else AllIcons.Nodes.Method
        else -> AllIcons.Nodes.Variable
    }
}

/** use `lib/math`、use java.awt.Color */
class CakeUse(node: ASTNode) : CakeElement(node) {
    val pathElement: PsiElement? get() = node.findChildByType(T.PATH)?.psi
    val path: String? get() = pathElement?.text?.trim('`')
    override fun getReference(): PsiReference? = pathElement?.let { CakeUseReference(this) }
}

/** 名前を使っている所 */
class CakeReferenceElement(node: ASTNode) : CakeElement(node) {
    override fun getReference(): PsiReference = CakeReference(this)
}
