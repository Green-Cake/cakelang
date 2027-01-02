package org.crpth.cake

import java.io.File
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

// ============================================================
// Java のクラスの取り込み: use java.awt.Color / use java.awt.*
//   構文解析のときに名前をクラスの参照に置き換える（java.awt.Color と書いたのと同じになる）。
//   書いた場所からそのブロックの終わりまで使え、ほかのファイルには伝わらない（Java の import と同じ）。
// 名前の優先順位（Java と同じ考え方）:
//   内側の宣言 → use で名指ししたクラス → 宣言と、use したファイルの名前 → 組み込みと prelude の名前 → .* のクラス
// ============================================================

/**
 * 同梱のライブラリ（クラスパスの直下の .cake）。use は、ファイルより先にここを探す（インタプリタ、コンパイル、構文解析で同じ規則）。
 * 「/」を含むパス（./dict など）は、いつもファイルを指す
 */
object CakeLibrary {
    /** use path が指すライブラリのファイル名。なければ null */
    fun find(path: String): String? {
        if ('/' in path || '\\' in path) return null
        val name = if (path.endsWith(".cake")) path else "$path.cake"
        if (name == "prelude.cake") return null // いつも読み込んであるので、use するものではない
        return name.takeIf { CakeLibrary::class.java.getResource("/$it") != null }
    }

    fun open(name: String): java.io.InputStream? = CakeLibrary::class.java.getResourceAsStream("/$name")

    /** ライブラリを表すキー。エラーの場所にも使う */
    fun key(name: String) = "<PRELUDE $name>"
}

/** use `path` で読むファイルの中身を調べる（.* のクラスと、ファイルが宣言する名前のどちらを使うか決めるため）*/
fun interface UseReader {
    /** (中身, そのファイルの中の use を読むもの)。見つからなければ null */
    fun open(path: String): Pair<String, UseReader>?

    companion object {
        val NONE = UseReader { null }

        /** 同梱のライブラリ。なければ dir のファイル（dir が null ならライブラリだけ）*/
        fun files(dir: File?): UseReader = UseReader { path ->
            CakeLibrary.find(path)?.let { lib ->
                return@UseReader CakeLibrary.open(lib)?.use { it.readBytes().toString(Charsets.UTF_8) to files(null) }
            }
            val n = if (path.endsWith(".cake")) path else "$path.cake"
            val f = dir?.let { d -> File(n).let { if (it.isAbsolute) it else File(d, n) } }?.takeIf { it.isFile }
            f?.let { it.readText() to files(it.absoluteFile.parentFile) }
        }
    }
}

/** 対話モードで、前の入力の use で取り込んだクラスとパッケージ */
class Imports(from: Imports? = null) {
    val classes: HashMap<String, String> = HashMap(from?.classes.orEmpty())
    val packages: ArrayList<String> = ArrayList(from?.packages.orEmpty())
    /** 前の入力で宣言した名前（use java.awt.* より優先する）*/
    val declared: HashSet<String> = HashSet(from?.declared.orEmpty())
}

/** ブロックの直下で宣言される名前と、use するファイル */
class BlockNames(val declared: Set<String>, val uses: List<String>) {

    companion object {
        /** src の from（'{' の直後かファイルの先頭）から始まるブロックを、中の波括弧は飛ばして調べる */
        fun scan(src: String, from: Int): BlockNames {
            val declared = HashSet<String>()
            val uses = ArrayList<String>()
            var i = from
            var depth = 0
            fun wordChar(c: Char) = c.isLetterOrDigit() || c == '_'
            fun skipWs() { while (i < src.length && src[i].isWhitespace()) i++ }
            fun word(): String { val s = i; while (i < src.length && wordChar(src[i])) i++; return src.substring(s, i) }
            fun until(c: Char) { while (i < src.length && src[i] != c) i++ }
            while (i < src.length) {
                val c = src[i]
                when {
                    src.startsWith("//", i) -> until('\n')
                    c == '"' -> { i++; while (i < src.length && src[i] != '"') { if (src[i] == '\\') i++; i++ }; i++ }
                    c == '`' -> { i++; until('`'); i++ }
                    c == '{' -> { depth++; i++ }
                    c == '}' -> { if (depth == 0) break; depth--; i++ }
                    wordChar(c) -> {
                        val member = i > 0 && (src[i - 1] == '$' || src[i - 1] == '.')
                        val w = word()
                        if (depth > 0 || member) continue
                        if (w == "let" || w == "var" || w == "namespace") {
                            skipWs()
                            if (src.getOrNull(i) == '(') {
                                i++
                                while (i < src.length && src[i] != ')') if (wordChar(src[i])) declared += word().removePrefix("_") else i++
                            } else declared += word()
                        } else if (w == "use") {
                            skipWs()
                            if (src.getOrNull(i) == '`') { val s = ++i; until('`'); uses += src.substring(s, minOf(i, src.length)).trim(); i++ }
                        }
                    }
                    else -> i++
                }
            }
            return BlockNames(declared, uses)
        }

        /** ファイルを use すると見えるようになる名前（その中の use も含む）*/
        fun exported(path: String, reader: UseReader, seen: MutableSet<String> = HashSet()): Set<String> {
            val (text, inner) = reader.open(path) ?: return emptySet()
            if (!seen.add(text)) return emptySet()
            val b = scan(text, 0)
            return b.declared + b.uses.flatMap { exported(it, inner, seen) }
        }
    }
}

internal object JavaClasses {

    private val builtin = setOf(
        "Int", "Double", "String", "Bool", "Long", "Float", "Short", "Byte", "Char", "Function", "Seq",
        "Unit", "Dyn", "Builder", "Maybe", "Result", "Self",
    )

    /** いつでも見える、組み込みと prelude の名前 */
    val rootNames: Set<String> by lazy { builtin + BlockNames.exported("prelude", UseReader.files(null)) }

    /** クラスの性質: null … ない、false … public でない、true … public */
    private val cache = ConcurrentHashMap<String, Int>()

    private fun state(name: String): Int = cache.getOrPut(name) {
        try {
            if (Modifier.isPublic(Class.forName(name, false, JavaClasses::class.java.classLoader).modifiers)) 2 else 1
        } catch (_: ClassNotFoundException) {
            0
        } catch (_: LinkageError) {
            0
        }
    }

    fun exists(name: String) = state(name) > 0
    fun isPublic(name: String) = state(name) == 2

    /** パッケージがあるか（JDK のモジュール、クラスパスのフォルダと jar）*/
    fun packageExists(name: String): Boolean {
        if (ModuleLayer.boot().modules().any { name in it.packages }) return true
        val dir = name.replace('.', '/') + "/"
        if (JavaClasses::class.java.classLoader.getResource(dir) != null) return true
        return System.getProperty("java.class.path").split(File.pathSeparator).filter { it.endsWith(".jar") }.any { p ->
            try {
                java.util.zip.ZipFile(p).use { z -> z.entries().asSequence().any { it.name.startsWith(dir) } }
            } catch (_: java.io.IOException) {
                false
            }
        }
    }
}
