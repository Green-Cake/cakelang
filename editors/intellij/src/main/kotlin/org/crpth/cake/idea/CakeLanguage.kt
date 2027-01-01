package org.crpth.cake.idea

import com.intellij.extapi.psi.PsiFileBase
import com.intellij.lang.Language
import com.intellij.openapi.fileTypes.LanguageFileType
import com.intellij.openapi.util.IconLoader
import com.intellij.psi.FileViewProvider
import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.IFileElementType
import com.intellij.psi.tree.TokenSet

object CakeLanguage : Language("Cake")

object CakeIcons {
    val FILE = IconLoader.getIcon("/icons/cake.svg", CakeIcons::class.java)
}

object CakeFileType : LanguageFileType(CakeLanguage) {
    override fun getName() = "Cake"
    override fun getDescription() = "Cake のソース"
    override fun getDefaultExtension() = "cake"
    override fun getIcon() = CakeIcons.FILE
}

class CakeFile(provider: FileViewProvider) : PsiFileBase(provider, CakeLanguage) {
    override fun getFileType() = CakeFileType
}

class CakeType(name: String) : IElementType(name, CakeLanguage)

/** 字句と、構文木の節の種類 */
object CakeTypes {
    val COMMENT = CakeType("COMMENT")
    val STRING = CakeType("STRING")
    val PATH = CakeType("PATH") // `lib/math`
    val NUMBER = CakeType("NUMBER")
    val IDENT = CakeType("IDENT")

    val KEYWORDS = listOf(
        "let", "var", "use", "namespace", "enum", "trait", "impl", "match", "return", "inline",
        "self", "Self", "super", "Super", "true", "false", "unit",
    ).associateWith { CakeType(it) }
    val LET = KEYWORDS.getValue("let")
    val VAR = KEYWORDS.getValue("var")
    val USE = KEYWORDS.getValue("use")
    val NAMESPACE = KEYWORDS.getValue("namespace")
    val ENUM = KEYWORDS.getValue("enum")
    val TRAIT = KEYWORDS.getValue("trait")
    val IMPL = KEYWORDS.getValue("impl")
    val MATCH = KEYWORDS.getValue("match")
    val INLINE = KEYWORDS.getValue("inline")
    val SELF = KEYWORDS.getValue("self")

    val LPAREN = CakeType("(")
    val RPAREN = CakeType(")")
    val LBRACKET = CakeType("[")
    val RBRACKET = CakeType("]")
    val LBRACE = CakeType("{")
    val RBRACE = CakeType("}")
    val LMATRIX = CakeType("[|")
    val RMATRIX = CakeType("|]")
    val COLON = CakeType(":")
    val COMMA = CakeType(",")
    val SEMICOLON = CakeType(";")
    val AT = CakeType("@")
    val DOT = CakeType(".")
    val DOLLAR = CakeType("$")
    val BAR = CakeType("|")
    val LT = CakeType("<")
    val GT = CakeType(">")
    val HASH = CakeType("#")
    val FAT_ARROW = CakeType("=>")
    val THIN_ARROW = CakeType("->")
    val OPERATOR = CakeType("OPERATOR")

    val FILE = IFileElementType(CakeLanguage)
    val DECLARATION = CakeType("DECLARATION")        // let 名前: 値
    val PATTERN_DECLARATION = CakeType("PATTERN_DECLARATION") // let (a, b): 値
    val NAMESPACE_DECLARATION = CakeType("NAMESPACE_DECLARATION")
    val VARIANT = CakeType("VARIANT")
    val FIELD = CakeType("FIELD")
    val BINDING = CakeType("BINDING")                // 引数と、パターンで受け取る名前
    val USE_STATEMENT = CakeType("USE_STATEMENT")
    val IMPLEMENTATION = CakeType("IMPLEMENTATION")  // @Trait { … }
    val BLOCK = CakeType("BLOCK")
    val GROUP = CakeType("GROUP")
    val ARM = CakeType("ARM")
    val REFERENCE = CakeType("REFERENCE")

    val COMMENTS = TokenSet.create(COMMENT)
    val STRINGS = TokenSet.create(STRING)
    val KEYWORD_SET = TokenSet.create(*KEYWORDS.values.toTypedArray())
}
