package org.crpth.cake.idea

import com.intellij.lexer.LexerBase
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType

/** 字句の規則は、処理系の CakeParser と同じ。途中まで書いた文字列や、知らない文字があっても止まらない */
class CakeLexer : LexerBase() {
    private var text: CharSequence = ""
    private var end = 0
    private var start = 0
    private var stop = 0
    private var type: IElementType? = null

    override fun start(buffer: CharSequence, startOffset: Int, endOffset: Int, initialState: Int) {
        text = buffer
        end = endOffset
        stop = startOffset
        advance()
    }

    override fun getState() = 0
    override fun getTokenType() = type
    override fun getTokenStart() = start
    override fun getTokenEnd() = stop
    override fun getBufferSequence() = text
    override fun getBufferEnd() = end

    override fun advance() {
        start = stop
        type = if (start >= end) null else next()
    }

    private fun at(i: Int): Char = if (i < end) text[i] else '\u0000'
    private inline fun skip(ok: (Char) -> Boolean) { while (stop < end && ok(text[stop])) stop++ }
    private fun name(c: Char) = c.isLetterOrDigit() || c == '_'

    private fun next(): IElementType {
        val c = text[start]
        stop = start + 1
        when {
            c.isWhitespace() || c == '\uFEFF' -> { skip { it.isWhitespace() }; return TokenType.WHITE_SPACE }
            c == '/' && at(stop) == '/' -> { skip { it != '\n' }; return CakeTypes.COMMENT }
            c == '"' -> {
                while (stop < end && text[stop] != '"') stop += if (text[stop] == '\\') 2 else 1
                stop = minOf(stop + 1, end)
                return CakeTypes.STRING
            }
            c == '`' -> {
                skip { it != '`' && it != '\n' }
                if (at(stop) == '`') stop++
                return CakeTypes.PATH
            }
            c.isDigit() -> {
                skip { it.isDigit() }
                val fraction = at(stop) == '.' && at(stop + 1).isDigit()
                if (fraction) { stop++; skip { it.isDigit() } }
                if ((at(stop) == 'f' || at(stop) == 'L' && !fraction) && !name(at(stop + 1))) stop++
                return CakeTypes.NUMBER
            }
            c.isLetter() || c == '_' -> {
                skip(::name)
                return CakeTypes.KEYWORDS[text.subSequence(start, stop).toString()] ?: CakeTypes.IDENT
            }
        }
        for ((s, t) in SYMBOLS) if (s[0] == c && s.indices.all { at(start + it) == s[it] }) { stop = start + s.length; return t }
        return TokenType.BAD_CHARACTER
    }

    companion object {
        /** 長いものから並べる */
        private val SYMBOLS: List<Pair<String, IElementType>> = listOf(
            "..<" to CakeTypes.OPERATOR, ".." to CakeTypes.OPERATOR, "=>" to CakeTypes.FAT_ARROW, "->" to CakeTypes.THIN_ARROW,
            "<-" to CakeTypes.OPERATOR, "<=" to CakeTypes.OPERATOR, ">=" to CakeTypes.OPERATOR, "&&" to CakeTypes.OPERATOR, "||" to CakeTypes.OPERATOR,
            "[|" to CakeTypes.LMATRIX, "|]" to CakeTypes.RMATRIX,
            "(" to CakeTypes.LPAREN, ")" to CakeTypes.RPAREN, "[" to CakeTypes.LBRACKET, "]" to CakeTypes.RBRACKET,
            "{" to CakeTypes.LBRACE, "}" to CakeTypes.RBRACE, ":" to CakeTypes.COLON, "," to CakeTypes.COMMA, ";" to CakeTypes.SEMICOLON,
            "@" to CakeTypes.AT, "." to CakeTypes.DOT, "$" to CakeTypes.DOLLAR, "|" to CakeTypes.BAR, "<" to CakeTypes.LT, ">" to CakeTypes.GT,
            "#" to CakeTypes.HASH,
        ) + "~?!&=+-*/%".map { it.toString() to CakeTypes.OPERATOR }
    }
}
