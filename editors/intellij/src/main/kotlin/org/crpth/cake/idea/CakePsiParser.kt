package org.crpth.cake.idea

import com.intellij.lang.ASTNode
import com.intellij.lang.PsiBuilder
import com.intellij.lang.PsiParser
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import org.crpth.cake.idea.CakeTypes as T

/**
 * エディタのための構文木を作る。式の優先順位は見ず、括弧の対応と、名前を宣言する所と使う所だけを分ける。
 * くわしい構文エラーは、処理系（CakeAnnotator）が調べる。ここで出すのは、括弧の過不足だけ
 */
class CakePsiParser : PsiParser {
    override fun parse(root: IElementType, builder: PsiBuilder): ASTNode {
        val file = builder.mark()
        Run(builder).file()
        file.done(root)
        return builder.treeBuilt
    }

    private class Run(private val b: PsiBuilder) {
        private val type get() = b.tokenType
        private fun at(vararg ts: IElementType) = ts.any { it == type }
        private fun closing() = type == null || at(T.RPAREN, T.RBRACKET, T.RBRACE, T.RMATRIX)

        /** 今の字句の前で改行しているか */
        private fun newLine(): Boolean {
            var i = -1
            while (true) {
                val t = b.rawLookup(i)
                if (t != TokenType.WHITE_SPACE && t != T.COMMENT) break
                i--
            }
            return b.originalText.subSequence(b.rawTokenTypeStart(i + 1), b.currentOffset).contains('\n')
        }

        private inline fun node(kind: IElementType, body: () -> Unit) {
            val m = b.mark()
            body()
            m.done(kind)
        }

        private fun token(kind: IElementType) = node(kind) { b.advanceLexer() }

        fun file() {
            while (!b.eof()) {
                statements()
                if (!b.eof()) { val m = b.mark(); b.advanceLexer(); m.error("対応する開き括弧がありません") }
            }
        }

        private fun statements(inEnum: Boolean = false) {
            while (!closing()) {
                val before = b.currentOffset
                if (at(T.SEMICOLON, T.COMMA)) b.advanceLexer()
                else if (inEnum && at(T.IDENT) && b.tokenText!![0].isUpperCase()) variant()
                else statement()
                if (b.currentOffset == before && !closing()) b.advanceLexer()
            }
        }

        private fun variant() = node(T.VARIANT) {
            b.advanceLexer()
            if (at(T.LBRACKET)) group()
            if (!newLine()) expression() // enum の行に続けて書いたもの
        }

        private fun statement() {
            when (type) {
                T.LET, T.VAR -> declaration()
                T.IMPL -> if (b.lookAhead(1) == T.LET) declaration() else expression()
                T.NAMESPACE -> node(T.NAMESPACE_DECLARATION) {
                    b.advanceLexer()
                    while (at(T.IDENT, T.DOT)) if (at(T.IDENT) && b.lookAhead(1) == T.DOT) reference() else b.advanceLexer()
                    if (at(T.LBRACE)) block { statements() }
                }
                T.USE -> node(T.USE_STATEMENT) {
                    b.advanceLexer()
                    while (!closing() && !at(T.SEMICOLON) && !newLine()) b.advanceLexer()
                }
                T.AT -> node(T.IMPLEMENTATION) {
                    b.advanceLexer()
                    while (!closing() && !at(T.SEMICOLON, T.LBRACE) && !newLine()) typeItem()
                    if (at(T.LBRACE)) block { statements() }
                }
                else -> expression()
            }
        }

        private fun declaration() {
            val m = b.mark()
            if (at(T.IMPL)) b.advanceLexer()
            b.advanceLexer() // let か var
            val next = b.lookAhead(1)
            // let P[a]: v、let E.V[a]: v、let (a, b): v は、名前の宣言ではなくパターン
            val named = at(T.IDENT) && !(b.tokenText!![0].isUpperCase() && (next == T.DOT || next == T.LBRACKET))
            if (named) b.advanceLexer()
            while (!at(T.COLON, T.SEMICOLON) && !closing() && !newLine()) if (named) typeItem() else pattern()
            if (at(T.COLON)) { b.advanceLexer(); expression() }
            m.done(if (named) T.DECLARATION else T.PATTERN_DECLARATION)
        }

        private fun reference() = token(T.REFERENCE)

        /** 型の注釈の一部 */
        private fun typeItem() {
            when (type) {
                T.IDENT -> reference()
                T.LPAREN, T.LBRACKET -> group()
                else -> b.advanceLexer()
            }
        }

        /** 文や値の終わりまで。inGroup なら、改行では終わらない */
        private fun expression(inGroup: Boolean = false, stop: IElementType? = null) {
            var first = true
            var open = true // 続きがいる所（演算子の後など）なら、改行しても終わらない
            while (!closing() && type != T.SEMICOLON && type != stop) {
                if (inGroup && at(T.COMMA)) return
                if (!first && !inGroup && !open && newLine()) return
                if (!first && !inGroup && at(T.LET, T.VAR, T.USE, T.NAMESPACE)) return
                open = at(T.OPERATOR, T.COMMA, T.COLON, T.FAT_ARROW, T.THIN_ARROW, T.LT, T.BAR, T.DOLLAR, T.DOT, T.HASH, T.AT) && b.tokenText != "!"
                item()
                first = false
            }
        }

        private fun item() {
            when (type) {
                T.IDENT -> reference()
                T.LPAREN, T.LBRACKET, T.LMATRIX -> group()
                T.LBRACE -> function()
                T.MATCH -> { b.advanceLexer(); if (at(T.LBRACE)) block { arms() } }
                T.ENUM -> { b.advanceLexer(); if (at(T.LBRACE)) block { statements(inEnum = true) } }
                T.TRAIT -> { b.advanceLexer(); if (at(T.LBRACE)) block { statements() } }
                else -> b.advanceLexer()
            }
        }

        private inline fun block(body: () -> Unit) = node(T.BLOCK) {
            b.advanceLexer()
            body()
            close(T.RBRACE, "}")
        }

        private fun close(kind: IElementType, text: String) {
            if (type == kind) b.advanceLexer() else b.error("'$text' が必要です")
        }

        private fun closer(open: IElementType?) = when (open) {
            T.LPAREN -> T.RPAREN to ")"
            T.LBRACKET -> T.RBRACKET to "]"
            else -> T.RMATRIX to "|]"
        }

        private fun group() = node(T.GROUP) {
            val open = type
            val (end, text) = closer(open)
            b.advanceLexer()
            while (!closing()) {
                if (at(T.COMMA, T.SEMICOLON)) { b.advanceLexer(); continue }
                if (open == T.LBRACKET) {
                    if (at(T.IMPL)) while (!closing() && !(at(T.IDENT) && b.lookAhead(1) == T.AT)) if (at(T.IDENT)) reference() else b.advanceLexer() // impl<Trait<A, B>> a@型
                    if (at(T.IDENT) && b.lookAhead(1) == T.AT) { field(); continue }
                }
                expression(inGroup = true)
            }
            close(end, text)
        }

        private fun field() = node(T.FIELD) {
            b.advanceLexer()
            while (!closing() && !at(T.COMMA)) typeItem()
        }

        /** { 引数 | 本体 } */
        private fun function() = block {
            if (hasParameters()) {
                var name = true
                while (!at(T.BAR) && !closing()) {
                    when {
                        at(T.COMMA) -> { name = true; b.advanceLexer() }
                        !name -> typeItem()
                        at(T.INLINE) -> b.advanceLexer()
                        at(T.IDENT) -> { name = false; binding() }
                        at(T.LPAREN) -> { name = false; pattern() }
                        else -> { name = false; b.advanceLexer() }
                    }
                }
                if (at(T.BAR)) b.advanceLexer()
            }
            statements()
        }

        private fun hasParameters(): Boolean {
            var depth = 0
            var i = 0
            while (true) {
                when (b.lookAhead(i++)) {
                    null, T.LBRACE, T.RBRACE, T.COLON, T.SEMICOLON, T.LET, T.VAR, T.DOLLAR, T.STRING, T.NUMBER -> return false
                    T.LPAREN, T.LBRACKET -> depth++
                    T.RPAREN, T.RBRACKET -> if (--depth < 0) return false
                    T.BAR -> if (depth == 0) return true
                    else -> {}
                }
            }
        }

        private fun arms() {
            while (!closing()) {
                if (at(T.SEMICOLON, T.COMMA)) { b.advanceLexer(); continue }
                node(T.ARM) {
                    while (!closing() && !at(T.FAT_ARROW, T.BAR, T.SEMICOLON)) pattern()
                    if (at(T.BAR)) { b.advanceLexer(); expression(stop = T.FAT_ARROW) }
                    if (at(T.FAT_ARROW)) { b.advanceLexer(); expression() }
                }
            }
        }

        private fun binding() = if (b.tokenText == "_") b.advanceLexer() else token(T.BINDING)

        private fun pattern() {
            when {
                at(T.LPAREN, T.LBRACKET, T.LMATRIX) -> node(T.GROUP) {
                    val (end, text) = closer(type)
                    val matrix = at(T.LMATRIX)
                    b.advanceLexer()
                    if (matrix && !closing()) { // [| r x c |] の x は、名前ではない
                        pattern()
                        if (at(T.IDENT) && b.tokenText == "x") b.advanceLexer()
                    }
                    while (!closing()) pattern()
                    close(end, text)
                }
                at(T.IDENT) -> {
                    val next = b.lookAhead(1)
                    if (next == T.COLON || next == T.DOT || next == T.LBRACKET || b.tokenText!![0].isUpperCase()) reference() else binding()
                }
                else -> b.advanceLexer()
            }
        }
    }
}
