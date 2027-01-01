package org.crpth.cake.idea

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.Annotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors as D
import com.intellij.openapi.editor.HighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.colors.TextAttributesKey.createTextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory
import com.intellij.openapi.options.colors.AttributesDescriptor
import com.intellij.openapi.options.colors.ColorDescriptor
import com.intellij.openapi.options.colors.ColorSettingsPage
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.intellij.psi.util.elementType
import org.crpth.cake.idea.CakeTypes as T

object CakeColors {
    val KEYWORD = createTextAttributesKey("CAKE_KEYWORD", D.KEYWORD)
    val COMMENT = createTextAttributesKey("CAKE_COMMENT", D.LINE_COMMENT)
    val STRING = createTextAttributesKey("CAKE_STRING", D.STRING)
    val PATH = createTextAttributesKey("CAKE_PATH", D.METADATA)
    val NUMBER = createTextAttributesKey("CAKE_NUMBER", D.NUMBER)
    val OPERATOR = createTextAttributesKey("CAKE_OPERATOR", D.OPERATION_SIGN)
    val BRACES = createTextAttributesKey("CAKE_BRACES", D.BRACES)
    val BRACKETS = createTextAttributesKey("CAKE_BRACKETS", D.BRACKETS)
    val PARENTHESES = createTextAttributesKey("CAKE_PARENTHESES", D.PARENTHESES)
    val TYPE = createTextAttributesKey("CAKE_TYPE", D.CLASS_NAME)
    val FUNCTION = createTextAttributesKey("CAKE_FUNCTION", D.FUNCTION_DECLARATION)
    val VARIABLE = createTextAttributesKey("CAKE_VARIABLE", D.GLOBAL_VARIABLE)
    val PARAMETER = createTextAttributesKey("CAKE_PARAMETER", D.PARAMETER)
    val MEMBER = createTextAttributesKey("CAKE_MEMBER", D.INSTANCE_FIELD)
}

class CakeSyntaxHighlighter : SyntaxHighlighterBase() {
    override fun getHighlightingLexer() = CakeLexer()
    override fun getTokenHighlights(t: IElementType): Array<TextAttributesKey> = pack(
        when (t) {
            T.COMMENT -> CakeColors.COMMENT
            T.STRING -> CakeColors.STRING
            T.PATH -> CakeColors.PATH
            T.NUMBER -> CakeColors.NUMBER
            T.LBRACE, T.RBRACE -> CakeColors.BRACES
            T.LBRACKET, T.RBRACKET, T.LMATRIX, T.RMATRIX -> CakeColors.BRACKETS
            T.LPAREN, T.RPAREN -> CakeColors.PARENTHESES
            T.OPERATOR, T.FAT_ARROW, T.THIN_ARROW, T.AT, T.DOLLAR, T.HASH, T.BAR, T.LT, T.GT -> CakeColors.OPERATOR
            TokenType.BAD_CHARACTER -> HighlighterColors.BAD_CHARACTER
            in T.KEYWORDS.values -> CakeColors.KEYWORD
            else -> null
        }
    )
}

class CakeSyntaxHighlighterFactory : SyntaxHighlighterFactory() {
    override fun getSyntaxHighlighter(project: Project?, file: VirtualFile?): SyntaxHighlighter = CakeSyntaxHighlighter()
}

/** 名前の役割ごとの色 */
class CakeAnnotator : Annotator {
    override fun annotate(e: PsiElement, holder: AnnotationHolder) {
        if (e.elementType != T.IDENT) return
        val p = e.parent
        val color = when {
            p is CakeNamed && p.nameIdentifier === e -> when {
                p.kind == T.BINDING -> CakeColors.PARAMETER
                p.kind == T.FIELD -> CakeColors.MEMBER
                p.kind == T.VARIANT || p.kind == T.NAMESPACE_DECLARATION || p is CakeDeclaration && p.isType -> CakeColors.TYPE
                p is CakeDeclaration && p.isFunction -> CakeColors.FUNCTION
                else -> CakeColors.VARIABLE
            }
            p is CakeReferenceElement -> when {
                CakeScopes.position(p).let { it == CakeScopes.Position.MEMBER || it == CakeScopes.Position.COPY } -> CakeColors.MEMBER
                e.text[0].isUpperCase() -> CakeColors.TYPE
                (p.reference as CakeReference).resolve().let { it is CakeNamed && it.kind == T.BINDING } -> CakeColors.PARAMETER
                else -> return
            }
            else -> return
        }
        holder.newSilentAnnotation(HighlightSeverity.INFORMATION).range(e).textAttributes(color).create()
    }
}

class CakeColorSettingsPage : ColorSettingsPage {
    override fun getDisplayName() = "Cake"
    override fun getIcon() = CakeIcons.FILE
    override fun getHighlighter() = CakeSyntaxHighlighter()
    override fun getColorDescriptors(): Array<ColorDescriptor> = ColorDescriptor.EMPTY_ARRAY
    override fun getAttributeDescriptors() = arrayOf(
        "キーワード" to CakeColors.KEYWORD, "コメント" to CakeColors.COMMENT, "文字列" to CakeColors.STRING, "ファイルのパス" to CakeColors.PATH,
        "数" to CakeColors.NUMBER, "演算子" to CakeColors.OPERATOR, "波括弧" to CakeColors.BRACES, "角括弧" to CakeColors.BRACKETS,
        "丸括弧" to CakeColors.PARENTHESES, "型" to CakeColors.TYPE, "関数の宣言" to CakeColors.FUNCTION, "変数の宣言" to CakeColors.VARIABLE,
        "引数" to CakeColors.PARAMETER, "メンバー" to CakeColors.MEMBER,
    ).map { (n, k) -> AttributesDescriptor(n, k) }.toTypedArray()

    override fun getAdditionalHighlightingTagToDescriptorMap() =
        mapOf("t" to CakeColors.TYPE, "f" to CakeColors.FUNCTION, "v" to CakeColors.VARIABLE, "p" to CakeColors.PARAMETER, "m" to CakeColors.MEMBER)

    override fun getDemoText() = """
        // 図形の面積
        use `math`

        let <t>Shape</t>: enum {
            <t>Circle</t>[<m>r</m>@<t>Double</t>]
            <t>Rect</t>[<m>w</m>@<t>Double</t>, <m>h</m>@<t>Double</t>]
        }
        let <f>area</f>@<t>Shape</t> -> <t>Double</t>: match {
            <t>Circle</t>[<p>r</p>] | <p>r</p> > 0.0 => 3.14 * <p>r</p> * <p>r</p>
            <t>Rect</t>[<p>w</p>, <p>h</p>] => <p>w</p> * <p>h</p>
            _ => 0.0
        }
        let <v>shapes</v>: #(2.0 ~ <t>Shape</t>.<t>Circle</t>, (3.0, 4.0) ~ <t>Shape</t>.<t>Rect</t>)
        shapes${'$'}<m>map</m> { <p>s</p> | "面積: " + (<p>s</p> ~ area) } ~ outln
    """.trimIndent()
}
