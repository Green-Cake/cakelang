package org.crpth.cake

import org.crpth.cake.node.*
import java.io.InputStream

class CakeParser(input: InputStream, private val name: String = "<input>") {

    constructor(source: String, name: String = "<string>") :
            this(source.byteInputStream(Charsets.UTF_8), name)

    object NodePositions {
        private val map: MutableMap<INode, SourcePos> =
            java.util.Collections.synchronizedMap(java.util.WeakHashMap())

        operator fun get(node: INode): SourcePos? = map[node]
        operator fun set(node: INode, pos: SourcePos?) {
            if (pos == null) map.remove(node) else map[node] = pos
        }
    }

    private val src: String = input.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")

    private val keywords = setOf("var", "let", "true", "false", "use", "namespace", "return", "self", "Self", "unit", "fail")

    private var pos = 0
    private var depth = 0 // 丸括弧のネスト。>0 の間は改行を読み飛ばす

    fun parse(): NodeBlock {
        val block = statements(null)
        if (pos < src.length) fail("予期しない文字 '${src[pos]}'")
        return block
    }

    private fun namespaceBody(): NodeBlock {
        pos++ // '{'
        val saved = depth
        depth = 0 // 波括弧の中では改行が文の区切り
        val body = statements('}')
        depth = saved
        pos++ // '}'
        return body
    }

    // closing が null ならファイル末尾まで、'}' なら閉じ括弧の手前までを読む
    private fun statements(closing: Char?): NodeBlock {
        val list = mutableListOf<INode>()
        while (true) {
            skipSeparators()
            val c = peek()
            if (c == null) {
                if (closing != null) fail("'$closing' が必要です")
                break
            }
            if (c == closing) break
            list += statement()
            skipWs()
            val n = peek()
            if (n != null && n != '\n' && n != ';' && n != closing)
                fail("予期しない文字 '$n'")
        }
        return NodeBlock(list)
    }

    private fun statement(): INode = marked(::statementBody)

    private fun statementBody(): INode {
        val start = pos
        val word = identifier()
        if (word != null) {
            skipWs()
            when {
                word == "return" -> {
                    val c = peek()
                    if (c == null || c == '\n' || c == ';' || c == '}') return NodeReturn(null) // 値なし
                    return NodeReturn(expr())
                }
                word == "use" -> {
                    if (peek() != '`') fail("use の後にバッククォートで囲んだパスが必要です（例: use `lib/math`）")
                    return NodeUse(backtickText("パス"))
                }
                word == "namespace" -> {
                    val path = mutableListOf(identifier() ?: fail("namespace の名前が必要です"))
                    while (peek() == '.') {
                        pos++
                        path += identifier() ?: fail("'.' の後に名前が必要です")
                    }
                    for (n in path) if (n in keywords) fail("'$n' は namespace 名にできません")
                    skipWs()
                    if (peek() != '{') fail("'{' が必要です")
                    pos++
                    val saved = depth
                    depth = 0 // 波括弧の中では改行が文の区切り
                    val body = statements('}')
                    depth = saved
                    pos++ // '}'

                    // namespace A.B { body } → namespace A { namespace B { body } }
                    var node: INode = NodeNamespace(path.last(), body)
                    for (n in path.dropLast(1).reversed()) node = NodeNamespace(n, NodeBlock(listOf(node)))
                    return node
                }
                word == "var" || word == "let" -> {
                    if (peek() == '(') return destructuring(word == "var")
                    val name = identifier() ?: fail("変数名が必要です")
                    if (name in keywords) fail("'$name' は変数名にできません")
                    skipWs()
                    if (peek() != ':') fail("':' が必要です")
                    pos++
                    skipAllWs()
                    return NodeVarDecl(name, word == "var", expr())
                }
                peek() == ':' -> { // 代入
                    if (word in keywords) fail("'$word' には代入できません")
                    pos++
                    skipAllWs()
                    return NodeAssign(word, expr())
                }
                else -> pos = start
            }
        }
        return expr()
    }

    private fun destructuring(mutable: Boolean): INode {
        pos++ // '('
        val names = mutableListOf<String>()
        while (true) {
            skipAllWs()
            val n = identifier() ?: fail("名前が必要です")
            if (n in keywords) fail("'$n' は変数名にできません")
            if (n != "_" && n in names) fail("名前が重複しています: $n")
            names += n
            skipAllWs()
            if (peek() == ',') { pos++; continue }
            break
        }
        if (peek() != ')') fail("')' が必要です")
        pos++
        skipWs()
        if (peek() != ':') fail("':' が必要です")
        pos++
        skipAllWs()
        return NodeDestructure(names, mutable, expr())
    }

    private fun expr(): INode = marked(::exprBody)

    private fun exprBody(): INode {
        var left = expr2()
        while (true) {
            skipWs()
            when {
                peek() == '?' -> {
                    val opAt = pos            // '?' の位置
                    pos++
                    val f = expr2()
                    left = NodeQuestion(left, f).also { it.pos = locate(opAt) }
                }
                else -> {
                    return left
                }
            }
        }
    }

    private fun expr2(): INode = marked(::expr2Body)

    private fun expr2Body(): INode {
        var left = comparison()
        while (true) {
            skipWs()
            when {
                peek() == '~' -> {
                    val opAt = pos            // '~' の位置
                    pos++
                    val f = factor()
                    left = NodeCall(f, if (left is NodeTuple) left.items else listOf(left)).also { it.pos = locate(opAt) }
                }
                else -> {
                    return left
                }
            }
        }
    }

    private fun comparison() = marked(::comparisonBody)

    private fun comparisonBody(): INode {
        val left = additive()
        skipWs()
        val op = when {
            src.startsWith("!=", pos) -> "!="
            src.startsWith("<=", pos) -> "<="
            src.startsWith(">=", pos) -> ">="
            peek() == '=' -> "="
            peek() == '<' -> "<"
            peek() == '>' -> ">"
            else -> return left
        }
        pos += op.length
        val right = additive()
        return when (op) {
            "=" -> NodeEq(left, right)
            "!=" -> NodeNeq(left, right)
            "<" -> NodeLt(left, right)
            ">" -> NodeGt(left, right)
            "<=" -> NodeLe(left, right)
            ">=" -> NodeGe(left, right)
            else -> throw RuntimeException()
        }
    }

    private fun additive() = marked(::additiveBody)

    // 元の expr() の中身（term を '+' '-' でつなぐ処理）はそのまま
    private fun additiveBody(): INode {
        var left = term()
        while (true) {
            skipWs()
            left = when (peek()) {
                '+' -> { pos++; NodePlus(left, term()) }
                '-' -> { pos++; NodeMinus(left, term()) }
                else -> return left
            }
        }
    }

    private fun factor() = marked(::factorBody)

    private fun factorBody(): INode {
        skipAllWs() // 演算子の直後は改行OK
        if (peek() == '-') {
            pos++
            return NodeMinus(NodeConst(0), factor())
        }
        return trailing(member(primary()))
    }

    private fun typeArgs(): List<INode>? {
        if (peek() != '<') return null
        pos++ // '<'
        val params = mutableListOf<INode>()
        skipAllWs()
        if (peek() != '>') {
            while (true) {
                skipAllWs()
                params += typeRef()
                skipAllWs()
                if (peek() == ',') { pos++; continue }
                break
            }
        }
        if (peek() != '>') fail("'>' が必要です")
        pos++
        return params
    }

    // 直後に隣接した '.name' があればフィールド参照（型に対するゲッター）
    private fun member(base: INode): INode {
        var node = base
        while (true) {
            val op = peek()
            if (op != '.' && op != '$') break
            val c = src.getOrNull(pos + 1)
            if (c == null || !(c.isLetter() || c == '_')) break
            val at = pos // '.' または '$' の位置
            pos++
            val name = identifier()!!
            val targs = typeArgs()
            node = (if (op == '.') NodeMember(node, name, targs) else NodeDollar(node, name, targs))
                .also { it.pos = locate(at) }
        }
        return node
    }

    private fun typeRef(): INode = member(primary())

    // 直後に続く { ... } を引数として渡す。f{a}{b} は ({a}, {b}) ~ f と同じ
    private fun trailing(base: INode): INode {
        val lambdas = mutableListOf<INode>()
        while (true) {
            skipWs()
            if (peek() != '{') break
            lambdas += functionLiteral()
        }
        return if (lambdas.isEmpty()) base else NodeCall(base, lambdas)
    }

    private fun term() = marked(::termBody)

    private fun termBody(): INode {
        var left = factor()
        while (true) {
            skipWs()
            left = when (peek()) {
                '#' -> { pos++; NodeGetter(left, factor()) }
                '&' -> { pos++; NodeCompose(left, factor()) }
                '*' -> { pos++; NodeTimes(left, factor()) }
                '/' -> { pos++; NodeDiv(left, factor()) }
                '%' -> { pos++; NodeMod(left, factor()) }
                else -> return left
            }
        }
    }

    private fun functionLiteral(): INode {
        pos++ // '{'
        val saved = depth
        depth = 0 // 波括弧の中では改行が再び文の区切りになる

        // 引数宣言 `a, b, c |` の先読み
        val start = pos
        val params = mutableListOf<String>()
        var ok = false
        while (true) {
            skipAllWs()
            val name = identifier() ?: break
            params += name
            skipAllWs()
            if (peek() == ',') { pos++; continue }
            ok = peek() == '|'
            break
        }
        if (ok) {
            pos++ // '|' を消費
            for ((i, p) in params.withIndex()) {
                if (p == "self") {
                    if (i != 0) fail("self は最初の引数にだけ使えます")
                } else if (p in keywords) {
                    fail("'$p' は引数名にできません")
                }
                if (p in params.subList(0, i)) fail("引数名が重複しています: $p")
            }
        } else {
            params.clear()
            pos = start
        }

        val body = statements('}')
        depth = saved
        pos++ // '}' を消費

        if (params.isEmpty()) return NodeFunction(body) // 暗黙の it

        // { x, y, z | body } -> { x | { y | { z | body } } }
        var node = NodeFunction(body, params.last())
        for (p in params.dropLast(1).reversed()) {
            node = NodeFunction(NodeBlock(listOf(node)), p)
        }
        return node
    }

    private fun primary() = marked(::primaryBody)

    private fun primaryBody(): INode {
        return when (val c = peek()) {
            '`' -> classRef()
            '[' -> recordType()
            '#' -> {

                pos++
                if(peek() != '(')
                    fail("予期しない文字 '${peek()}'")

                pos++
                depth++
                val first = expr()
                skipWs()
                val result: INode
                if (peek() == ',') {
                    val items = mutableListOf(first)
                    while (peek() == ',') {
                        pos++
                        items += expr()
                        skipWs()
                    }
                    result = NodeList(items)
                } else {
                    result = first
                }
                if (peek() != ')') fail("')' が必要です")
                depth--
                pos++
                result

            }
            '(' -> {
                pos++
                depth++
                val first = expr()
                skipWs()
                val result: INode
                if (peek() == ',') {
                    val items = mutableListOf(first)
                    while (peek() == ',') {
                        pos++
                        items += expr()
                        skipWs()
                    }
                    result = NodeTuple(items)
                } else {
                    result = first
                }
                if (peek() != ')') fail("')' が必要です")
                depth--
                pos++
                result
            }
            '{' -> functionLiteral()
            '"' -> NodeConst(string())
            in '0'..'9' -> number()
            else -> {
                if (c != null && (c.isLetter() || c == '_')) {
                    when (val name = identifier()!!) {
                        "true" -> NodeConst(true)
                        "false" -> NodeConst(false)
                        "var", "let", "use, namespace", "return" -> fail("'$name' は文の先頭でのみ使えます")
                        else -> NodeVar.of(name)
                    }
                } else {
                    fail("予期しない文字 '${c ?: "EOF"}'")
                }
            }
        }
    }

    private fun backtickText(what: String): String {
        pos++ // 開始の '`'
        val start = pos
        while (peek()?.let { it != '`' && it != '\n' } == true) pos++
        if (peek() != '`') fail("'`' が必要です")
        val text = src.substring(start, pos).trim()
        if (text.isEmpty()) fail("${what}が空です")
        pos++ // 終わりの '`'
        return text
    }


    private fun classRef(): INode {
        val name = backtickText("クラス名")
        return NodeClassRef(name, typeArgs())
    }

    // primary = ... | '[' NAME '@' primary (',' NAME '@' primary)* ']'
    private fun recordType(): INode {
        pos++ // '['
        depth++ // 角括弧の中は改行を許可
        val fields = mutableListOf<Pair<String, INode>>()
        while (true) {
            skipWs()
            val name = identifier() ?: fail("フィールド名が必要です")
            if (name in keywords) fail("'$name' はフィールド名にできません")
            if (fields.any { it.first == name }) fail("フィールド名が重複しています: $name")
            skipWs()
            if (peek() != '@') fail("'@' で型を指定してください")
            pos++
            skipWs()
            fields += name to typeRef()
            skipWs()
            if (peek() == ',') { pos++; continue }
            break
        }
        if (peek() != ']') fail("']' が必要です")
        depth--
        pos++ // ']'
        skipWs()
        val body = if (peek() == '{') namespaceBody() else null
        return NodeRecordType(fields, body)
    }

    private fun number(): INode {
        val start = pos
        while (peek()?.isDigit() == true) pos++
        // '.' の後に数字が続くときだけ小数とみなす
        if (peek() == '.' && pos + 1 < src.length && src[pos + 1].isDigit()) {
            pos++
            while (peek()?.isDigit() == true) pos++
            return NodeConst(src.substring(start, pos).toDouble())
        }
        val text = src.substring(start, pos)
        return NodeConst(text.toIntOrNull() ?: fail("Intの範囲外です: $text"))
    }

    private fun string(): String {
        pos++ // 開始の "
        val sb = StringBuilder()
        while (true) {
            val c = peek() ?: fail("文字列が閉じられていません")
            pos++
            when (c) {
                '"' -> return sb.toString()
                '\\' -> {
                    val e = peek() ?: fail("不正なエスケープです")
                    pos++
                    sb.append(
                        when (e) {
                            'n' -> '\n'
                            't' -> '\t'
                            'r' -> '\r'
                            '"' -> '"'
                            '\\' -> '\\'
                            else -> fail("不明なエスケープ: \\$e")
                        }
                    )
                }
                else -> sb.append(c)
            }
        }
    }

    private fun identifier(): String? {
        val c = peek() ?: return null
        if (!(c.isLetter() || c == '_')) return null
        val start = pos
        while (peek()?.let { it.isLetterOrDigit() || it == '_' } == true) pos++

        if(peek() == '!') pos++

        return src.substring(start, pos)
    }

    private fun peek(): Char? = if (pos < src.length) src[pos] else null

    // 追加: '//' から行末の手前まで読み飛ばす（改行は消費しない）
    private fun skipComment() {
        while (peek()?.let { it != '\n' } == true) pos++
    }

    // 改行以外の空白とコメントを読み飛ばす（depth>0 なら改行も）
    private fun skipWs() {
        while (true) {
            val c = peek() ?: return
            if (src.startsWith("//", pos)) { skipComment(); continue }
            if (c == '\n' && depth == 0) return
            if (!c.isWhitespace()) return
            pos++
        }
    }

    // 改行を含む空白とコメントを読み飛ばす
    private fun skipAllWs() {
        while (true) {
            if (src.startsWith("//", pos)) skipComment()
            else if (peek()?.isWhitespace() == true) pos++
            else return
        }
    }

    // 文の区切り（空白、改行、;）とコメントをまとめて読み飛ばす
    private fun skipSeparators() {
        while (true) {
            val c = peek() ?: return
            when {
                src.startsWith("//", pos) -> skipComment()
                c.isWhitespace() || c == ';' -> pos++
                else -> return
            }
        }
    }

    private val lineStarts: IntArray = run {
        val starts = ArrayList<Int>()
        starts.add(0)
        src.forEachIndexed { i, c -> if (c == '\n') starts.add(i + 1) }
        starts.toIntArray()
    }

    private fun locate(offset: Int): SourcePos {
        var i = lineStarts.binarySearch(offset)
        if (i < 0) i = -i - 2 // offset より前の、最後の行頭
        return SourcePos(name, i + 1, offset - lineStarts[i] + 1)
    }

    // pos から空白・コメントを読み飛ばした先（式の実際の先頭）。pos は動かさない
    private fun tokenStart(from: Int): Int {
        var i = from
        while (i < src.length) {
            if (src[i].isWhitespace()) i++
            else if (src.startsWith("//", i)) { while (i < src.length && src[i] != '\n') i++ }
            else break
        }
        return i
    }

    // 返ってきたノードに、まだ位置がなければ、式の先頭の位置を付ける
    private inline fun marked(build: () -> INode): INode {
        val start = tokenStart(pos)
        val node = build()
        if (node.pos == null) node.pos = locate(start)
        return node
    }

    private fun fail(msg: String): Nothing =
        throw RuntimeException("パースエラー (${locate(pos)}): $msg")

}