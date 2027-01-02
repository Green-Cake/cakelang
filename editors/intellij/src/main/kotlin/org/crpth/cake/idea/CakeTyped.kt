package org.crpth.cake.idea

import com.intellij.lang.documentation.AbstractDocumentationProvider
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.util.text.HtmlChunk
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.util.elementType
import org.crpth.cake.compile.CakeCheck
import org.crpth.cake.idea.CakeTypes as T

/** 処理系の型検査を使って、値のメンバーと、名前の型を調べる */
object CakeTyped {
    /** offset の前の $ の左にある値のメンバー。分からなければ null */
    fun members(file: CakeFile, offset: Int): List<CakeCheck.Member>? {
        val text = file.text
        var from = offset
        while (from > 0 && Character.isJavaIdentifierPart(text[from - 1]) && text[from - 1] != '$') from--
        var to = offset
        while (to < text.length && Character.isJavaIdentifierPart(text[to]) && text[to] != '$') to++
        val before = named(text.substring(0, from) + CakeCheck.CARET)
        // 書きかけで全体が読めなければ、ここまでを読む
        return sequenceOf(before + named(text.substring(to)), before + closing(before)).firstNotNullOfOrNull { t ->
            CakeProblems.source(file, t)?.let { s -> attempt(s) { CakeCheck.members(it.text, it.name, it.dir, it.unsaved) } }
        }
    }

    /** ほかの所にも書きかけの $ があると全体を読めないので、名前のない $ に仮の名前を付ける */
    private fun named(text: String): String = buildString {
        val lexer = CakeLexer()
        lexer.start(text)
        while (lexer.tokenType != null) {
            append(text, lexer.tokenStart, lexer.tokenEnd)
            if (lexer.tokenType == T.DOLLAR && text.getOrNull(lexer.tokenEnd)?.let(Character::isJavaIdentifierStart) != true) append("CakeNoName")
            lexer.advance()
        }
    }

    /** text の、閉じていない括弧を閉じるもの */
    private fun closing(text: String): String {
        val open = ArrayDeque<String>()
        val lexer = CakeLexer()
        lexer.start(text)
        while (lexer.tokenType != null) {
            when (lexer.tokenType) {
                T.LBRACE -> open.addLast("}")
                T.LPAREN -> open.addLast(")")
                T.LBRACKET -> open.addLast("]")
                T.LMATRIX -> open.addLast("|]")
                T.RBRACE, T.RPAREN, T.RBRACKET, T.RMATRIX -> open.removeLastOrNull()
            }
            lexer.advance()
        }
        return open.reversed().joinToString("") { "\n$it" }
    }

    /** 名前 leaf の型。分からなければ null */
    fun typeOf(leaf: PsiElement): String? {
        val file = leaf.containingFile as? CakeFile ?: return null
        val parent = leaf.parent
        var param = -1
        val at: PsiElement = when {
            parent is CakeReferenceElement -> when (CakeScopes.position(parent)) {
                CakeScopes.Position.MEMBER, CakeScopes.Position.QUALIFIED -> CakeScopes.previous(parent)!!
                CakeScopes.Position.PLAIN -> parent
                CakeScopes.Position.COPY -> return null
            }
            parent is CakeDeclaration && !parent.isType -> parent
            // 関数の引数。直前の , の数が、何番目かになる
            parent is CakeNamed && parent.kind == T.BINDING && parent.parent.elementType == T.BLOCK -> {
                val siblings = generateSequence(parent.prevSibling) { it.prevSibling }.toList()
                param = siblings.count { it.elementType == T.COMMA }
                parent.parent
            }
            else -> return null
        }
        val offset = named(file.text.substring(0, at.textRange.startOffset)).length
        val text = named(file.text)
        val line = text.substring(0, offset).count { it == '\n' } + 1
        val column = offset - (text.lastIndexOf('\n', offset - 1) + 1) + 1
        return CakeProblems.source(file, text)?.let { s -> attempt(s) { CakeCheck.typeAt(it.text, it.name, it.dir, line, column, leaf.text, param, it.unsaved) } }
    }

    private fun <R> attempt(s: CakeProblems.Source, body: (CakeProblems.Source) -> R?): R? = try {
        body(s)
    } catch (e: ProcessCanceledException) {
        throw e
    } catch (_: StackOverflowError) {
        null // 深すぎる式
    } catch (e: Exception) {
        logger<CakeTyped>().warn("Cake の型を調べられませんでした: ${s.name}", e)
        null
    }
}

/** 名前にカーソルを置くか Ctrl+Q を押すと、その型、宣言、宣言の前のコメントを出す */
class CakeDocumentation : AbstractDocumentationProvider() {
    // Java のメンバーのように宣言のない名前でも、型は出す
    override fun getCustomDocumentationElement(editor: Editor, file: PsiFile, context: PsiElement?, offset: Int): PsiElement? =
        context?.takeIf { it.containingFile is CakeFile && it.elementType == T.IDENT }?.let { leaf ->
            (leaf.parent as? CakeReferenceElement)?.let { CakeScopes.resolve(it).singleOrNull() } ?: leaf.parent
        }

    override fun generateDoc(element: PsiElement?, original: PsiElement?): String? {
        if (element == null) return null
        val declared = element as? CakeNamed
        val leaf = original?.takeIf { it.elementType == T.IDENT } ?: declared?.nameIdentifier ?: return null
        val type = CakeTyped.typeOf(leaf)
        if (type == null && declared == null) return null
        fun code(s: String) = HtmlChunk.tag("pre").addText(s).toString()
        return buildString {
            if (type != null) append(code(leaf.text + ": " + type))
            if (declared != null) {
                append(code(declared.containingFile.name + "  " + declared.header.trim()))
                comment(declared)?.let { append(HtmlChunk.div().addText(it).toString()) }
            }
        }
    }

    /** 宣言のすぐ前の行に続けて書いた // のコメント */
    private fun comment(e: PsiElement): String? {
        val lines = ArrayDeque<String>()
        var x = e.prevSibling
        while (x != null) {
            if (x is PsiWhiteSpace) { if (x.text.count { it == '\n' } > 1) break }
            else if (x is PsiComment) {
                // 前の文と同じ行にあるコメントは、その文のもの
                val before = x.prevSibling
                if (before != null && !(before is PsiWhiteSpace && '\n' in before.text)) break
                lines.addFirst(x.text.removePrefix("//").trim())
            } else break
            x = x.prevSibling
        }
        return lines.joinToString(" ").ifEmpty { null }
    }
}
