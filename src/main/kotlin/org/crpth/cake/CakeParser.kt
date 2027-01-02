package org.crpth.cake

import org.crpth.cake.compile.NodeTypeExpr
import org.crpth.cake.compile.TypeExpr
import org.crpth.cake.compile.typeParamNames
import org.crpth.cake.func.CakeArgument
import org.crpth.cake.node.*
import org.crpth.cake.type.Boxes
import java.io.InputStream
import java.util.Collections
import java.util.WeakHashMap

/** 使っていれば自動で use する dict.cake と、そのもとになる名前 */
private const val DICT_FILE = "dict"
private val DICT_NAMES = setOf("Dict", "Set", "Dicts")
private val DICT_MEMBERS = setOf("groupBy", "countBy")

class CakeParser(input: InputStream, private val name: String = "<input>", private val uses: UseReader = UseReader.NONE, private val imports: Imports? = null) {

    constructor(source: String, name: String = "<string>", uses: UseReader = UseReader.NONE, imports: Imports? = null) :
            this(source.byteInputStream(Charsets.UTF_8), name, uses, imports)

    object NodePositions {
        private val map: MutableMap<INode, SourcePos> =
            Collections.synchronizedMap(WeakHashMap())

        operator fun get(node: INode): SourcePos? = map[node]
        operator fun set(node: INode, pos: SourcePos?) {
            if (pos == null) map.remove(node) else map[node] = pos
        }
    }

    private val src: String = input.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")

    private val keywords = setOf("var", "let", "true", "false", "use", "namespace", "return", "self", "Self", "unit", "trait", "impl", "enum", "match", "super", "Super", "inline")

    // 囲んでいる型の本体ごとに、<- U[…] で継承しているか（super を使えるか）
    private val superCtx = ArrayList<Boolean>()
    // まだ super$m か super ~ Super.m の形になっていない super と、その位置
    private val looseSupers = java.util.IdentityHashMap<INode, Int>()

    private var pos = 0
    // 囲んでいる関数の引数: $x の対象（"self" / "it"）。どちらでもなければ null
    // 囲んでいる関数ごとに、$x の左辺になりうる名前（self という名前の引数と、暗黙の引数 it）
    private val dollarSubjects = ArrayList<Set<String>>()
    private var depth = 0 // 丸括弧のネスト。>0 の間は改行を読み飛ばす
    private var fixedPos: SourcePos? = null // パーサーが作ったソースを読むとき: すべてのノードの位置
    private var usesDict = false // Dict か Set、#(キー: 値)、groupBy を使っているか
    private var usesBox = false // trait Box を使っているか
    private var usesOperators = false // 演算子の trait（@Add など）を実装する型があるか
    private var inTrait = false // trait { … } の直下: 値のない let m@型 を書ける
    private var inImpl = false  // @Trait { … } の直下: impl let を書ける
    // 型の本体の中のメソッドでは、フィールド名だけで self$field / it$field を書ける
    //   fieldCtx … (フィールド名, その本体が始まったときの locals の深さ)
    //   locals   … 囲んでいる関数ごとの、引数と let の名前（フィールド名を隠す）
    private val fieldCtx = ArrayList<Pair<Set<String>, Int>>()
    private val locals = ArrayList<MutableSet<String>>()

    // ---- use java.awt.Color / use java.awt.* ----

    /** 読んでいるブロック。params は、関数の本体ならその引数 */
    private inner class Block(start: Int, val params: Set<String>) {
        val classes = HashMap<String, String>()   // 名指しした名前 → クラス
        val packages = ArrayList<String>()        // .* の前（パッケージかクラス）
        val names by lazy { BlockNames.scan(src, start) }
        val used by lazy { names.uses.flatMap { BlockNames.exported(it, uses) }.toSet() }
    }
    private val blocks = ArrayList<Block>()
    private var top: Block? = null // imports を渡されたときの、いちばん外側
    private var bodyParams: Set<String> = emptySet() // 次に読むブロックの引数

    /** use の後: a.b.Class か a.b.* */
    private fun javaImport(): INode {
        val at = pos
        fun bad(msg: String): Nothing { pos = at; fail(msg) }
        val segs = mutableListOf(identifier() ?: fail("use の後には、Java のクラス（use java.awt.Color、use java.awt.*）か、バッククォートで囲んだ .cake のパス（use `lib/math`）が必要です"))
        var all = false
        while (peek() == '.') {
            pos++
            if (peek() == '*') { pos++; all = true; break }
            segs += identifier() ?: fail("'.' の後に名前か * が必要です")
        }
        if (segs == listOf("static")) bad("use static はありません。クラスを use して、Math.max のように書いてください")
        val path = segs.joinToString(".")
        val block = blocks.last()
        if (all) {
            val base = javaClassName(segs) ?: path.takeIf { JavaClasses.packageExists(it) } ?: bad("パッケージが見つかりません: $path")
            if (base !in block.packages) block.packages += base
            return NodeConst(Unit)
        }
        if (segs.size == 1) bad("$path: Java のクラスはパッケージから書いてください（.cake のファイルなら use `$path`）")
        val cls = javaClassName(segs) ?: bad(
            if (javaClassName(segs.dropLast(1)) != null) "$path はクラスではありません（static のメンバーは取り込めません）"
            else "クラスが見つかりません: $path"
        )
        if (!JavaClasses.isPublic(cls)) bad("public なクラスではありません: $path")
        val simple = segs.last()
        block.classes[simple]?.let { if (it != cls && imports?.classes?.get(simple) != it) bad("$simple は、すでに use で取り込んでいます: ${it.replace('$', '.')}") }
        if (simple in block.names.declared) bad("$simple は、このブロックで宣言している名前と重なっています: $path")
        block.classes[simple] = cls
        return NodeConst(Unit)
    }

    /** use で取り込んだクラスのうち、名前 name が指すもの。変数や型の名前として宣言されていれば null */
    private fun importedClass(name: String): String? {
        if (blocks.none { name in it.classes || (it.packages.isNotEmpty() && name[0].isUpperCase()) }) return null
        val found = LinkedHashSet<String>()
        if (name[0].isUpperCase()) for (b in blocks) for (p in b.packages) {
            val c = if (JavaClasses.exists(p)) "$p$$name" else "$p.$name"
            if (JavaClasses.isPublic(c)) found += c
        }
        if (found.isEmpty() && blocks.none { name in it.classes }) return null
        for (b in blocks.asReversed()) {
            if (name in b.params) return null
            b.classes[name]?.let { return it }
            if (name in b.names.declared || name in b.used || b === blocks[0] && imports?.declared?.contains(name) == true) return null
        }
        if (name in JavaClasses.rootNames) return null
        if (found.size > 1) fail("$name はどのクラスか決まりません（${found.joinToString("、") { it.replace('$', '.') }}）。使う方を use で名指ししてください")
        return found.firstOrNull()
    }

    /** 取り込んだクラスの参照。Line2D.Double のように、続く名前が入れ子のクラスならそこまで読む */
    private fun importedRef(name: String): INode? {
        var cls = importedClass(name) ?: return null
        while (peek() == '.' && src.getOrNull(pos + 1)?.isUpperCase() == true) {
            var q = pos + 1
            while (q < src.length && (src[q].isLetterOrDigit() || src[q] == '_')) q++
            val inner = cls + "$" + src.substring(pos + 1, q)
            if (!JavaClasses.isPublic(inner)) break
            cls = inner
            pos = q
        }
        return NodeClassRef(cls, typeArgs())
    }

    fun parse(): NodeBlock {
        val block = statements(null)
        imports?.let { it.classes += top!!.classes; it.packages += top!!.packages - it.packages.toSet(); it.declared += top!!.names.declared + top!!.used; it.classes.keys -= top!!.names.declared }
        if (pos < src.length) fail("予期しない文字 '${src[pos]}'")
        // @Add { … } などがあれば operators.cake を、Box を使っていれば boxing.cake を、Dict などを使っていれば dict.cake を読み込む
        val libs = listOfNotNull(Operators.FILE.takeIf { usesOperators }, Boxes.FILE.takeIf { usesBox }, DICT_FILE.takeIf { usesDict })
        if (libs.isEmpty()) return block
        return NodeBlock(libs.map { l -> NodeUse(l).also { it.pos = locate(0) } } + block.children).also { it.pos = block.pos }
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
        blocks += Block(pos, bodyParams)
        if (blocks.size == 1 && imports != null) top = blocks[0].also { b -> b.classes += imports.classes - b.names.declared; b.packages += imports.packages }
        bodyParams = emptySet()
        try { return statementList(closing) } finally { blocks.removeAt(blocks.size - 1) }
    }

    private fun statementList(closing: Char?): NodeBlock {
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
        ordered(list)?.let { list += it }
        checkOperators(list)
        return NodeBlock(list)
    }

    private fun statement(): INode = marked(::statementBody).also {
        looseSupers.values.minOrNull()?.let { at -> pos = at; fail("super は super\$m か super ~ Super.m の形で使います") }
    }

    /** super / super$m */
    private fun superValue(at: Int): INode {
        fun bad(msg: String): Nothing { pos = at; fail(msg) }
        if (superCtx.lastOrNull() != true) bad("super は、親のある型（let T: [...] <- U[...]）の本体の中でのみ使えます")
        if (dollarSubjects.none { "self" in it }) bad("super は、self を受け取る関数の中でのみ使えます")
        if (peek() == '$' && src.getOrNull(pos + 1)?.let { it.isLetter() || it == '_' } == true) {
            pos++
            val name = identifier()!!
            return superDollar(name, typeArgs(), at)
        }
        return NodeSuper().also { looseSupers[it] = at }
    }

    private fun superDollar(name: String, targs: List<INode>?, at: Int): INode =
        NodeDollar(NodeVar.of("self", null).also { it.pos = locate(at) }, name, targs, viaSuper = true).also { it.pos = locate(at) }

    /** (a, super) ~ Super.m → (a) ~ super$m。その形でなければ null */
    private fun superCall(args: List<INode>, f: INode): INode? {
        val s = args.last() as? NodeSuper ?: return null
        val m = (if (f is NodeCall) f.target else f) as? NodeMember ?: return null
        if ((m.target as? NodeVar)?.name != "Super") return null
        val at = looseSupers.remove(s)!!
        val rest = (f as? NodeCall)?.args.orEmpty() + args.dropLast(1)
        val d = superDollar(m.name, m.typeArgNodes, at)
        return if (rest.isEmpty()) d else NodeCall(d, rest)
    }

    private fun statementBody(): INode {
        if (peek() == '@') return implBlock()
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
                    if (peek() != '`') return javaImport()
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
                word == "impl" -> {
                    if (!inImpl) fail("impl は @Trait { … } の中でのみ使えます")
                    val w = identifier()
                    if (w != "let") fail("impl の後には let が必要です")
                    skipWs()
                    val d = letDecl(false) as? NodeVarDecl ?: fail("impl let には値が必要です")
                    d.impl = true
                    return d
                }
                word == "var" || word == "let" -> {
                    if (peek() == '(') return destructuring(word == "var")
                    return letDecl(word == "var")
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

    /** let / var の後: 名前<型引数>@型: 値。trait の直下では「: 値」を省ける（実装する型が書くメンバー）*/
    private fun letDecl(mutable: Boolean): INode {
        val start = pos
        val matrix = src.startsWith("[|", pos) || src.startsWith("#(", pos) // let [| a, b; c, d |]: m、let #(a, _rest): xs
        val name = if (matrix) Matrices.TYPE else identifier() ?: fail("変数名が必要です")
        if (matrix || (name[0].isUpperCase() && (peek() == '.' || peek() == '['))) {
            // let Maybe.Value[value]: v … パターンで受け取る（合わなければエラー）
            pos = start
            val p = wholePattern()
            skipWs()
            if (peek() != ':') fail("':' が必要です")
            pos++
            skipAllWs()
            locals.lastOrNull()?.addAll(p.names())
            return NodePatternDecl(p, expr())
        }
        if (name in keywords) fail("'$name' は変数名にできません")
        skipWs()

        val targsAt = pos
        var targs = typeArgs() ?: emptyList()
        skipWs()
        val ann = annotation()
        // let f<T!>@T! -> T! … <T!> は型引数の宣言（書かなくても同じ）。
        // 注釈に出てこない <Int!> は、いちばん外側の Int へのオーバーロード
        val declared = targs.map { t -> (t as? NodeVar)?.takeIf { it.findRoot && it.typeArgs == null }?.name }
        val used = ann?.typeParamNames().orEmpty()
        if (declared.any { it != null && it in used }) {
            if (null in declared) { pos = targsAt; fail("型引数の宣言（T!）と、オーバーロードの型は一緒に書けません") }
            declared.firstOrNull { it !in used }?.let { pos = targsAt; fail("型引数 $it! が、@ の後の型で使われていません") }
            targs = emptyList()
        }

        if (peek() != ':') {
            if (inTrait && ann != null && !mutable && targs.isEmpty()) return NodeAbstractMember(name, ann)
            fail("':' が必要です")
        }
        pos++
        skipAllWs()

        locals.lastOrNull()?.add(name)
        val init = expr()
        if (init is NodeEnum) init.selfName = name
        // let Maybe<T!>: enum { … }、let Box<T!>: trait { … } … <T!> は enum や trait の型引数（オーバーロードではない）
        if (targs.isNotEmpty() && targs.all { it is NodeVar && it.findRoot && it.typeArgs == null }) {
            val ps = targs.map { (it as NodeVar).name }
            if (init is NodeEnum) return NodeVarDecl(name, mutable, emptyList(), init.withTypeParams(ps), ann)
            if (init is NodeTrait) {
                if (ps.toSet().size != ps.size) { pos = targsAt; fail("型引数の名前が重複しています") }
                return NodeVarDecl(name, mutable, emptyList(), init.withTypeParams(ps), ann)
            }
        }
        return NodeVarDecl(name, mutable, targs, init, ann)
    }

    // ---- enum と match ----

    /** enum { Variant[fields] { body } … } */
    private fun enumBody(): INode {
        skipWs()
        if (peek() != '{') fail("enum の後には '{' が必要です")
        pos++
        val saved = depth
        depth = 0
        val variants = ArrayList<Pair<String, NodeRecordType>>()
        val members = ArrayList<INode>() // let と @Trait { … }（すべてのバリアントに共通）
        val start = pos
        blocks += Block(pos, bodyParams)
        bodyParams = emptySet()
        while (true) {
            skipSeparators()
            if (peek() == '}') break
            val at = pos
            if (peek() == '@' || identifier().also { pos = at } in setOf("let", "var")) {
                members += enumMember()
                skipWs()
                val n = peek()
                if (n != null && n != '\n' && n != ';' && n != '}') fail("予期しない文字 '$n'")
                continue
            }
            val name = identifier() ?: fail("バリアントの名前が必要です")
            if (!name[0].isUpperCase()) fail("バリアントの名前は大文字で始めてください: $name")
            if (variants.any { it.first == name }) fail("バリアントの名前が重複しています: $name")
            skipWs()
            val node = when (peek()) {
                '[' -> (recordType(variant = true) as NodeRecordType).also { if (it.parent != null) fail("enum のバリアントは継承できません") }
                // フィールドの並び（リスト）はレコードのクラスのキーなので、バリアントごとに別のものにする
                '{' -> NodeRecordType(ArrayList(), typeBody(emptySet(), true))
                else -> NodeRecordType(ArrayList(), null)
            }
            node.pos = locate(at)
            variants += name to node
            skipWs()
            val n = peek()
            if (n != null && n != '\n' && n != ';' && n != '}') fail("予期しない文字 '$n'")
        }
        blocks.removeAt(blocks.size - 1)
        pos++ // '}'
        depth = saved
        if (members.isEmpty()) {
            for ((_, v) in variants) (v.body as? NodeBlock)?.children?.firstOrNull { it is NodeVarDecl && it.impl }
                ?.let { throw CakeError("パースエラー: impl let ${(it as NodeVarDecl).name}: 実装するメンバーが enum の本体にありません", it.pos) }
            return NodeEnum(variants)
        }
        members.firstOrNull { m -> m is NodeVarDecl && variants.any { it.first == m.name } }
            ?.let { throw CakeError("パースエラー: ${(it as NodeVarDecl).name} は、バリアントと名前が重複しています", it.pos) }
        val body = NodeBlock(members.filter { it !is NodeAbstractMember }).also { it.pos = locate(start) }
        val base = NodeRecordType(ArrayList(), body).also { it.pos = locate(start) }
        return NodeEnum(variants, emptyList(), base, members.filterIsInstance<NodeAbstractMember>())
    }

    /** enum の本体の let と @Trait { … }。値のない let m@型 は、バリアントが impl let で実装する */
    private fun enumMember(): INode {
        val savedTrait = inTrait
        val savedImpl = inImpl
        inTrait = true
        inImpl = false
        fieldCtx += emptySet<String>() to locals.size
        superCtx += false
        return try { statement() } finally {
            fieldCtx.removeAt(fieldCtx.size - 1)
            superCtx.removeAt(superCtx.size - 1)
            inTrait = savedTrait
            inImpl = savedImpl
        }
    }

    /** レコード型の本体 { … }。overrides … 親（か enum）のメンバーを impl let で上書きできるか */
    private fun typeBody(fields: Set<String>, overrides: Boolean): NodeBlock {
        fieldCtx += fields to locals.size
        val savedTrait = inTrait
        val savedImpl = inImpl
        inTrait = false
        inImpl = overrides
        superCtx += overrides
        return try { namespaceBody() } finally {
            fieldCtx.removeAt(fieldCtx.size - 1)
            superCtx.removeAt(superCtx.size - 1)
            inTrait = savedTrait
            inImpl = savedImpl
        }
    }

    /** match { パターン => 式 … } */
    private fun matchBody(): INode {
        skipWs()
        if (peek() != '{') fail("match の後には '{' が必要です")
        pos++
        val saved = depth
        depth = 0
        val arms = ArrayList<MatchArm>()
        while (true) {
            skipSeparators()
            if (peek() == '}') break
            val p = wholePattern()
            skipWs()
            var guard: INode? = null
            locals += p.names().toMutableSet() // 受け取った名前は、フィールド名を隠す
            val body = try {
                if (peek() == '|') { // パターン | 条件 => 式
                    pos++
                    skipAllWs()
                    guard = expr()
                    skipWs()
                }
                if (!src.startsWith("=>", pos)) fail("'=>' が必要です")
                pos += 2
                skipAllWs()
                armBlock() ?: expr()
            } finally { locals.removeAt(locals.size - 1) }
            arms += MatchArm(p, body, guard)
            skipWs()
            val n = peek()
            if (n != null && n != '\n' && n != ';' && n != '}') fail("予期しない文字 '$n'")
        }
        if (arms.isEmpty()) fail("match には少なくとも1つの枝が必要です")
        pos++ // '}'
        depth = saved
        return NodeMatch(arms)
    }

    /**
     * 枝の本体が { 文; 文; … } のブロックなら読む（引数のある { x | … } は関数の値なので、普通の式として読む）。
     * ブロックの後に ~ などが続くなら、{ … } を関数の値として書いた式なので、読み直す。
     */
    private fun armBlock(): INode? {
        if (peek() != '{' || hasParams()) return null
        val start = pos
        val block = namespaceBody()
        block.pos = locate(start)
        skipWs()
        val n = peek()
        if (n == null || n == '\n' || n == ';' || n == '}') return block
        pos = start
        return null
    }

    /** '{' の後が、引数の宣言（a, b@型, (c, d) |）か。読み進めない */
    private fun hasParams(): Boolean {
        val start = pos
        val saved = depth
        depth = 0
        pos++
        try {
            while (true) {
                skipWs()
                inlineMark()
                if (identifier() != null) {
                    skipWs()
                    if (peek() == '@') {
                        // 型注釈: '|' か ',' まで読み飛ばす（括弧と <…> の中の ',' は数えない）
                        var nest = 0
                        while (true) {
                            val c = peek() ?: return false
                            when {
                                c == '\n' || c == '{' || c == '}' || c == ';' -> return false
                                c == '(' || c == '<' -> nest++
                                c == ')' || (c == '>' && src[pos - 1] != '-') -> nest--
                                nest == 0 && (c == ',' || c == '|') -> break
                            }
                            pos++
                        }
                    }
                } else if (peek() != '(' || destructuringLeft(lookahead = true) == null) return false
                skipAllWs()
                if (peek() == ',') { pos++; continue }
                return peek() == '|' && src.getOrNull(pos + 1) != '|'
            }
        } finally {
            pos = start
            depth = saved
        }
    }

    /**
     * パターン:
     *   _                              … 何にでも合う
     *   名前（小文字で始まる）         … 何にでも合い、その名前で受け取る
     *   数 / "文字列" / true / false / unit
     *   Maybe.Value[p, …] / Value[p, …] / Null … enum のバリアント（[...] を省くとフィールドは見ない）
     *   Person[p, …] / Person[age: p]   … レコード（名前を付ければ、書いたフィールドだけを見る。バリアントでも同じ）
     *   #(p, p) / #(p, _rest, p)       … Seq（_名前 は残りの要素。1 つだけ書ける）
     *   #("key": p, …)                 … Dict（書いたキーだけを見る）
     *   [| p, p; p, p |]               … 行列の要素（行は ; で区切る）
     *   [| p x p |]                    … 行列の行数と列数
     *                                    行列の中で同じ名前を2回書くと、値が等しいときだけ合う（[| n x n |] は正方行列）
     */
    private fun wholePattern(): Pattern {
        val at = pos
        val p = pattern()
        val names = p.names()
        names.firstOrNull { n -> names.count { it == n } > 1 }?.let { pos = at; fail("パターンの中で名前が重複しています: $it") }
        return p
    }

    private fun pattern(): Pattern {
        skipWs()
        val c = peek() ?: fail("パターンが必要です")
        if (src.startsWith("[|", pos)) return matrixPattern()
        if (src.startsWith("#(", pos)) return seqPattern()
        if (c == '"') return Pattern.Lit(string())
        if (c.isDigit() || (c == '-' && src.getOrNull(pos + 1)?.isDigit() == true)) {
            val neg = c == '-'
            if (neg) pos++
            val v = (number() as NodeConst).value
            return Pattern.Lit(if (!neg) v else when (v) { is Int -> -v; is Double -> -v; is Long -> -v; is Float -> -v; else -> v })
        }
        val at = pos
        val first = identifier() ?: fail("パターンが必要です")
        when (first) {
            "_" -> return Pattern.Wild
            "true" -> return Pattern.Lit(true)
            "false" -> return Pattern.Lit(false)
            "unit" -> return Pattern.Lit(Unit)
        }
        if (!first[0].isUpperCase()) {
            if (first in keywords) fail("'$first' は名前にできません")
            return Pattern.Bind(first)
        }
        val path = mutableListOf(first)
        while (peek() == '.' && src.getOrNull(pos + 1)?.isLetter() == true) {
            pos++
            path += identifier()!!
        }
        fun ref(names: List<String>): INode {
            var node: INode = NodeVar.of(names[0], null).also { it.pos = locate(at) }
            for (seg in names.drop(1)) node = NodeMember(node, seg).also { it.pos = locate(at) }
            return node
        }
        val prefix = if (path.size > 1) ref(path.dropLast(1)) else null
        var fields: ArrayList<String>? = null
        var subs: List<Pattern>? = null
        if (peek() == '[') {
            pos++
            val list = ArrayList<Pattern>()
            skipAllWs()
            if (peek() != ']') {
                while (true) {
                    val name = fieldName()
                    if (list.isNotEmpty() && (name == null) != (fields == null)) fail("[ ] の中で、順番に並べる形と 名前: パターン を混ぜることはできません")
                    if (name != null) {
                        if (fields?.contains(name) == true) fail("フィールドが重複しています: $name")
                        fields = (fields ?: ArrayList()).also { it += name }
                    }
                    list += pattern()
                    skipAllWs()
                    if (peek() == ',') { pos++; skipAllWs(); continue }
                    break
                }
            }
            if (peek() != ']') fail("']' が必要です")
            pos++
            subs = list
        }
        return Pattern.Variant(prefix, path.last(), subs, fields, ref(path))
    }

    /** 名前: … なら、名前と ':' を読む。そうでなければ読み進めずに null */
    private fun fieldName(): String? {
        val start = pos
        val name = identifier()
        skipWs()
        if (name != null && peek() == ':') { pos++; skipAllWs(); return name }
        pos = start
        return null
    }

    /** #(p, _rest, p) か #("key": p, …) */
    private fun seqPattern(): Pattern {
        val at = pos
        pos += 2
        val items = ArrayList<Pattern>()
        val values = ArrayList<Pattern>()
        var rest = -1
        var restName: String? = null
        skipAllWs()
        while (peek() != ')') {
            val start = pos
            val word = identifier()
            if (word != null && word.length > 1 && word[0] == '_') {
                if (rest >= 0) { pos = start; fail("残りの要素を受け取る名前（_rest など）は、1 つだけ書けます") }
                rest = items.size
                restName = word.drop(1)
            } else {
                pos = start
                items += pattern()
            }
            skipAllWs()
            if (peek() == ':') {
                val key = items.lastOrNull()
                if (rest >= 0 || values.size != items.size - 1) fail("#( ) の中で、値だけのものと、キー: 値 を混ぜることはできません")
                if (key !is Pattern.Lit) { pos = start; fail("Dict のパターンのキーには、数、文字列、true、false だけを書けます") }
                if (items.dropLast(1).any { (it as Pattern.Lit).value == key.value }) { pos = start; fail("キーが重複しています: $key") }
                pos++
                skipAllWs()
                values += pattern()
                skipAllWs()
            } else if (values.isNotEmpty()) fail("':' とパターンが必要です（#(キー: パターン, …) の途中です）")
            if (peek() != ',') break
            pos++
            skipAllWs()
        }
        if (peek() != ')') fail("')' が必要です")
        pos++
        if (values.isEmpty()) return Pattern.Seq(items, rest, restName)
        usesDict("Dict")
        return Pattern.Dict(NodeVar.of("Dict", null).also { it.pos = locate(at) }, items.map { (it as Pattern.Lit).value }, values)
    }

    /** [| の後の p x p。大きさのパターンでなければ、読み進めずに null */
    private fun matrixSize(): List<Pattern>? {
        val start = pos
        fun part(): Pattern? {
            skipAllWs()
            val c = peek() ?: return null
            if (c.isDigit()) {
                var n = 0L
                while (peek()?.isDigit() == true) n = minOf(n * 10 + (src[pos++] - '0'), Int.MAX_VALUE.toLong())
                return Pattern.Lit(n.toInt())
            }
            val nm = identifier() ?: return null
            return if (nm == "_") Pattern.Wild else if (nm in keywords || nm[0].isUpperCase()) null else Pattern.Bind(nm)
        }
        val rows = part()
        skipAllWs()
        if (rows != null && peek() == 'x' && src.getOrNull(pos + 1).let { it != null && (it.isWhitespace() || it.isDigit()) }) {
            pos++
            val cols = part()
            skipAllWs()
            if (cols != null && src.startsWith("|]", pos)) return listOf(rows, cols)
        }
        pos = start
        return null
    }

    /** , と ; で区切った [| … |] の中身を、行ごとに読む */
    private fun <T> matrixRows(item: () -> T): List<List<T>> {
        val rows = ArrayList<MutableList<T>>()
        rows += ArrayList<T>()
        while (true) {
            skipAllWs()
            rows.last() += item()
            skipAllWs()
            when {
                peek() == ',' -> pos++
                peek() == ';' -> { pos++; rows += ArrayList<T>() }
                src.startsWith("|]", pos) -> break
                else -> fail("行列の中では ',' か ';' か '|]' が必要です")
            }
        }
        if (rows.any { it.size != rows[0].size }) fail("行列の行の長さがそろっていません（${rows.joinToString("、") { "${it.size}" }}）")
        pos += 2
        return rows
    }

    private fun matrixType(at: Int): INode = NodeVar.of(Matrices.TYPE, null).also { it.pos = locate(at) }

    private fun matrixPattern(): Pattern {
        val at = pos
        pos += 2
        val size = matrixSize()?.also { pos += 2 }
        val rows = if (size == null) matrixRows { pattern() } else emptyList()
        val items = size ?: rows.flatten()
        // 同じ名前の2回目からは、1回目と等しいことを調べる
        val seen = HashMap<String, Int>()
        val same = ArrayList<Pair<Int, Int>>()
        val subs = items.mapIndexed { i, p ->
            val first = (p as? Pattern.Bind)?.let { seen.putIfAbsent(it.name, i) } ?: return@mapIndexed p
            same += first to i
            Pattern.Wild
        }
        return Pattern.Matrix(matrixType(at), size != null, rows.size, rows.firstOrNull()?.size ?: 0, subs, same)
    }

    /** [| 1, 2; 3, 4 |] … (行数, 列数, 要素) ~ Matrix.ofValues */
    private fun matrixLiteral(): INode {
        val at = pos
        pos += 2
        depth++
        val rows = matrixRows { expr() }
        depth--
        val f = NodeMember(matrixType(at), "ofValues").also { it.pos = locate(at) }
        return NodeCall(f, listOf(NodeConst(rows.size), NodeConst(rows[0].size), NodeSeq(rows.flatten())).onEach { it.pos = locate(at) })
    }

    /** trait { … } */
    private fun traitBody(): INode {
        skipWs()
        if (peek() != '{') fail("trait の後には '{' が必要です")
        val savedTrait = inTrait
        val savedImpl = inImpl
        inTrait = true
        inImpl = false
        val body = try { namespaceBody() } finally { inTrait = savedTrait; inImpl = savedImpl }
        val abstracts = body.children.filterIsInstance<NodeAbstractMember>().map { it.name to it.type }
        val defaults = body.children.filter { it !is NodeAbstractMember }
        defaults.firstOrNull { it !is NodeVarDecl }?.let { fail("trait の中には let だけを書けます") }
        return NodeTrait(abstracts, NodeBlock(defaults)).also { it.operators = isLibrary(Operators.FILE); it.box = isLibrary(Boxes.FILE) }
    }

    /** @ や impl<…> の trait: 名前 ('.' 名前)* と、その型引数（Box<Int> の Int。実行時には使わない）*/
    private fun traitRef(): Pair<INode, List<TypeExpr>> {
        val at = pos
        val t = typeAtom()
        if (t is TypeExpr.JClass) { // Java の interface かクラス（Comparator<String> のように型引数を付けてもよい）
            return NodeClassRef(t.className, null).also { it.pos = locate(at) } to typeArgList()
        }
        if (t !is TypeExpr.Name) { pos = at; fail("trait の名前が必要です") }
        var node: INode = NodeVar.of(t.path[0] + if (t.isParam) "!" else "", null).also { it.pos = locate(at) }
        for (seg in t.path.drop(1)) node = NodeMember(node, seg).also { it.pos = locate(at) }
        return node to t.args
    }

    /** 読んでいるのが、同梱の file.cake か */
    private fun isLibrary(file: String) = this.name == CakeLibrary.key("$file.cake")

    private fun usesDict(name: String) {
        if (name in DICT_NAMES && !isLibrary(DICT_FILE) && blocks.none { name in it.names.declared || name in it.used }) usesDict = true
    }

    private fun usesBox(name: String) {
        usesDict(name)
        if (name == Boxes.TRAIT && !isLibrary(Boxes.FILE) && blocks.none { name in it.names.declared || name in it.used }) usesBox = true
    }

    /** @Trait { impl let … } */
    private fun implBlock(): INode {
        pos++ // '@'
        skipWs()
        val at = pos
        val (trait, args) = traitRef()
        if (trait is NodeVar && trait.name in Operators.MEMBERS && blocks.none { trait.name in it.names.declared || trait.name in it.used }) usesOperators = true
        if (trait is NodeVar) usesBox(trait.name)
        skipWs()
        if (trait is NodeVar && trait.name == Operators.AUTO_HASH && blocks.none { trait.name in it.names.declared || trait.name in it.used }) return autoHash(trait)
        if (peek() != '{') fail("@${"trait"} の後には '{' が必要です")
        val savedTrait = inTrait
        val savedImpl = inImpl
        inTrait = false
        inImpl = true
        val body = try { namespaceBody() } finally { inTrait = savedTrait; inImpl = savedImpl }
        if (trait is NodeVar && args.isNotEmpty() && trait.name in Operators.BINARY.values && blocks.none { trait.name in it.names.declared || trait.name in it.used })
            return mixedOperator(trait.name, at, args, body)
        return NodeImpl(trait, body, args)
    }

    /**
     * @Sub<R, V> { impl let sub: … }（右辺の型が R で、結果の型が V の演算）:
     * let sub<R>@R -> Self -> V: … というオーバーロードにする。R を変えて、いくつでも書ける
     */
    private fun mixedOperator(trait: String, at: Int, args: List<TypeExpr>, body: NodeBlock): INode {
        val member = Operators.MEMBERS.getValue(trait)
        val end = pos
        fun bad(message: String): Nothing { pos = at; fail(message) }
        if (args.size != 2) bad("@$trait の型引数は、右辺の型と結果の型の 2 つです（@$trait<右辺, 結果>）")
        if (trait == "Add" && args[0].toString() == "String") bad("文字列との + は、いつも文字列の連結になるので、@Add<String, …> は書けません")
        val d = body.children.singleOrNull() as? NodeVarDecl
        if (d == null || !d.impl || d.name != member) bad("@$trait<…> の { } には、impl let $member: … を 1 つだけ書きます")
        pos = at
        identifier()
        skipWs()
        val right = typeArgs()!!.first()
        pos = end
        val self = TypeExpr.Name(listOf("Self"), emptyList(), false, d.pos)
        return NodeVarDecl(member, false, listOf(right), d.init, d.typeAnn ?: TypeExpr.Fn(args[0], TypeExpr.Fn(self, args[1], d.pos), d.pos))
            .also { it.pos = d.pos; it.operator = trait }
    }

    /** @Sub と @Sub<R, V> を、同じ型に書いていないか */
    private fun checkOperators(list: List<INode>) {
        val mixed = list.mapNotNull { (it as? NodeVarDecl)?.operator }.toSet()
        for (n in list) if (n is NodeImpl) (n.trait as? NodeVar)?.name?.takeIf { it in mixed }
            ?.let { throw CakeError("パースエラー: @$it と @$it<…> は一緒に書けません。@$it の方も @$it<Self, Self> と書いてください", n.pos) }
    }

    /** 本体に @Ord があれば、Java の Comparable の実装（自分で書いていれば足さない）*/
    private fun ordered(list: List<INode>): INode? {
        val impls = list.filterIsInstance<NodeImpl>()
        val ord = impls.firstOrNull { (it.trait as? NodeVar)?.name == Operators.ORD } ?: return null
        if (blocks.any { Operators.ORD in it.names.declared || Operators.ORD in it.used }) return null // 自分で定義した Ord
        if (impls.any { (it.trait as? NodeClassRef)?.className == Operators.COMPARABLE }) return null
        val sub = CakeParser(Operators.COMPARABLE_BODY)
        sub.fixedPos = ord.pos
        sub.inImpl = true
        return NodeImpl(NodeClassRef(Operators.COMPARABLE, null).also { it.pos = ord.pos }, sub.statements(null).also { it.pos = ord.pos },
            listOf(TypeExpr.Name(listOf("Self"), emptyList(), false, ord.pos))).also { it.pos = ord.pos }
    }

    /** @AutoHash（後の { } は省ける）: すべてのフィールドから計算する Hash の実装にする */
    private fun autoHash(name: INode): INode {
        val at = pos
        if (peek() == '{') { pos++; skipSeparators(); if (peek() == '}') pos++ else { pos = at; fail("AutoHash の { } の中には何も書けません（自分で書くときは @Hash { impl let hash: … }）") } }
        usesOperators = true
        val sub = CakeParser(Operators.AUTO_HASH_BODY)
        sub.fixedPos = name.pos
        sub.inImpl = true
        return NodeImpl(NodeVar.of("Hash", null).also { it.pos = name.pos }, sub.statements(null).also { it.pos = name.pos }).also { it.auto = true }
    }

    /** lookahead が true なら、名前の並びでなければ（{ (n - 1) ~ f } など）エラーにせず null を返す */
    private fun destructuringLeft(lookahead: Boolean = false): List<String>? {

        if(peek() != '(') return null

        pos++ // '('
        val names = mutableListOf<String>()
        while (true) {
            skipAllWs()
            val n = identifier() ?: return null
            if (lookahead && (n in keywords || (n != "_" && n in names))) return null // { (true, a) ~ f } など
            if (n in keywords) fail("'$n' は変数名にできません")
            if (n != "_" && n in names) fail("名前が重複しています: $n")
            names += n
            skipAllWs()
            if (peek() == ',') { pos++; continue }
            break
        }

        if (peek() != ')') { if (lookahead) return null; fail("')' が必要です") }
        pos++
        skipWs()
        return names
    }

    private fun destructuring(mutable: Boolean): INode {

        val names = destructuringLeft() ?: fail("名前が必要です")
        locals.lastOrNull()?.addAll(names.map { it.removePrefix("_") })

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
        var left = logicOr()
        while (true) {
            skipWs()
            when {
                peek() == '~' -> {
                    val opAt = pos            // '~' の位置
                    pos++
                    val f = factor()
                    val items = if (left is NodeTuple) left.items else listOf(left)
                    left = (superCall(items, f) ?: NodeCall(f, items)).also { it.pos = locate(opAt) }
                    skipWs()
                    if (src.startsWith("&&", pos) || src.startsWith("||", pos))
                        fail("&& と || は ~ より先に結び付くので、(値 ~ 関数) のように ( ) で囲んでください")
                }
                else -> {
                    return left
                }
            }
        }
    }

    // a || b   … && より弱く、~ より強い
    private fun logicOr(): INode = marked {
        var left = logicAnd()
        while (true) {
            skipWs()
            if (!src.startsWith("||", pos)) break
            val at = pos
            pos += 2
            skipAllWs()
            left = NodeLogic(left, logicAnd(), false).also { it.pos = locate(at) }
        }
        left
    }

    // a && b
    private fun logicAnd(): INode = marked {
        var left = comparison()
        while (true) {
            skipWs()
            if (!src.startsWith("&&", pos)) break
            val at = pos
            pos += 2
            skipAllWs()
            left = NodeLogic(left, comparison(), true).also { it.pos = locate(at) }
        }
        left
    }

    private fun comparison() = marked(::comparisonBody)

    private fun comparisonBody(): INode {
        val left = range()
        skipWs()
        val op = when {
            src.startsWith("!=", pos) -> "!="
            src.startsWith("<=", pos) -> "<="
            src.startsWith(">=", pos) -> ">="
            src.startsWith("=>", pos) -> return left // match の枝の条件の終わり
            peek() == '=' -> "="
            peek() == '<' -> "<"
            peek() == '>' -> ">"
            else -> return left
        }
        pos += op.length
        val right = range()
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

    // a..b（b を含む）と a..<b（b を含まない）。(a, b) ~ irange と (a, b - 1) ~ irange の書き換え
    private fun range(): INode = marked {
        val left = additive()
        skipWs()
        if (!src.startsWith("..", pos)) return@marked left
        val at = locate(pos)
        pos += 2
        val until = peek() == '<'
        if (until) pos++
        skipAllWs()
        val to = additive()
        val last = if (until) NodeMinus(to, NodeConst(1)).also { it.pos = to.pos } else to
        NodeCall(NodeVar.of("irange", null).also { it.pos = at }, listOf(left, last)).also { it.pos = at }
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
        return when {
            peek() == '-' -> {
                pos++
                NodeMinus(NodeConst(0), factor())
            }
            else -> {
                val base = member(primary())
                // R[title: "x"] … 型 R の値のコピーを作る関数
                if (peek() == '[' && (base is NodeVar || base is NodeMember) && isCopyLiteral()) trailing(copyLiteral(base))
                else trailing(base)
            }
        }
    }

    private fun typeArgs(): List<INode>? {
        if (peek() != '<') return null
        pos++ // '<'
        val params = mutableListOf<INode>()
        skipAllWs()
        if (peek() != '>') {
            while (true) {
                skipAllWs()
                val at = pos
                val t = typeRef()
                // <Int?> … Maybe<Int>
                params += if (peek() != '?') t else { pos = at; NodeTypeExpr(typeExpr()).also { it.pos = locate(at) } }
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
            if (name in DICT_MEMBERS) usesDict("Dict")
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
                '&' -> if (src.startsWith("&&", pos)) return left else { pos++; NodeCompose(left, factor()) }
                '*' -> { pos++; NodeTimes(left, factor()) }
                '/' -> { pos++; NodeDiv(left, factor()) }
                '%' -> { pos++; NodeMod(left, factor()) }
                else -> return left
            }
        }
    }

    /** 引数や型の前の inline（その場で実行する関数だけを受け取る印）。後に名前が続かなければ、読み進めない */
    private fun inlineMark(): Boolean {
        val at = pos
        if (identifier() == "inline") {
            skipWs()
            if (peek()?.let { it.isLetter() || it == '_' || it == '(' } == true) return true
        }
        pos = at
        return false
    }

    private fun functionLiteral(): INode {
        pos++ // '{'
        val saved = depth
        depth = 0 // 波括弧の中では改行が再び文の区切りになる

        // 引数宣言 `a, b, c |` の先読み
        val start = pos

        val params = mutableListOf<CakeArgument>()
        val paramTypes = mutableListOf<TypeExpr?>()
        val inlines = mutableListOf<Boolean>()
        var ok = false
        while (true) {

            skipWs()
            val inline = inlineMark()
            val name = identifier()
            inlines += inline

            params +=
                if(name == null)
                    CakeArgument.Destructuring(destructuringLeft(lookahead = true) ?: break)
                else
                    CakeArgument.Single(name)
            skipWs()
            paramTypes += if (name != null) annotation() else null

            skipAllWs()
            if (peek() == ',') { pos++; continue }
            ok = peek() == '|' && src.getOrNull(pos + 1) != '|' // a || b は引数の宣言ではない
            break
        }
        if (ok) {
            pos++ // '|' を消費
            for ((i, p) in params.withIndex()) {
                when (p) {
                    is CakeArgument.Single -> {
                        if (p.name == "self") {
                            if (i != params.size - 1) fail("self は最後の引数にだけ使えます")
                            if (inlines[i]) fail("self に inline は付けられません")
                        } else if (p.name in keywords) {
                            fail("'${p.name}' は引数名にできません")
                        }
                    }
                    is CakeArgument.Destructuring -> {
                        if (inlines[i]) fail("分解して受け取る引数に inline は付けられません")
                        p.names.firstOrNull { it in keywords }?.let { fail("'$it' は引数名にできません") }
                    }
                    else -> {}
                }

                val paramNames = params.asSequence().flatMap { p ->
                    when(p) {
                        is CakeArgument.Destructuring -> p.names
                        is CakeArgument.Single -> listOf(p.name)
                        CakeArgument.Void -> emptyList()
                    }
                }
                if (paramNames.hasDuplicate()) {
                    val seen = HashSet<String>()
                    fail("引数名が重複しています: ${paramNames.first { !seen.add(it) }}")
                }

            }
        } else {
            params.clear()
            paramTypes.clear()
            pos = start
        }

        val last = params.lastOrNull()
        locals += params.flatMap { p ->
            when (p) {
                is CakeArgument.Single -> listOf(p.name)
                is CakeArgument.Destructuring -> p.names.map { it.removePrefix("_") }
                else -> emptyList()
            }
        }.toMutableSet()
        dollarSubjects += when {
            last == null -> setOf("it")
            params.any { it is CakeArgument.Single && it.name == "self" } -> setOf("self")
            else -> emptySet()
        }
        val savedTrait = inTrait
        val savedImpl = inImpl
        inTrait = false
        inImpl = false
        bodyParams = params.flatMap { p ->
            when (p) {
                is CakeArgument.Single -> listOf(p.name)
                is CakeArgument.Destructuring -> p.names.map { it.removePrefix("_") }
                else -> emptyList()
            }
        }.toSet()
        val body = try { statements('}') } finally {
            locals.removeAt(locals.size - 1)
            dollarSubjects.removeAt(dollarSubjects.size - 1)
            inTrait = savedTrait
            inImpl = savedImpl
        }
        depth = saved
        pos++ // '}' を消費

        if (params.isEmpty()) return NodeFunction(body) // 暗黙の it

        // { x, y, z | body } -> { x | { y | { z | body } } }
        var node = NodeFunction(body, params.last(), paramTypes.last()).also { it.inline = inlines[params.size - 1] }
        for (i in params.indices.reversed().drop(1)) {
            node = NodeFunction(NodeBlock(listOf(node)), params[i], paramTypes[i]).also { it.inline = inlines[i] }
        }
        node.arity = params.size
        return node
    }

    private fun primary() = marked(::primaryBody)

    private fun primaryBody(): INode {
        return when (val c = peek()) {
            '$' -> {
                val at = pos // '.' または '$' の位置
                pos++
                val name = identifier() ?: fail("'$' の後に名前が必要です")
                val targs = typeArgs()
                // $x は self$x か it$x（self に x がなければ it）
                NodeDollar(dollarSubject(name, at), name, targs).also { it.pos = locate(at) }
            }
            '`' -> classRef()
            '[' -> if (src.startsWith("[|", pos)) matrixLiteral() else if (isCopyLiteral()) copyLiteral(null) else recordType()
            '#' -> {

                pos++
                if(peek() != '(')
                    fail("予期しない文字 '${peek()}'")

                pos++
                depth++
                val at = pos - 2
                val items = mutableListOf<INode>()
                val values = mutableListOf<INode>() // #(キー: 値, …) の値
                skipWs()
                if (peek() != ')') {
                    while (true) {
                        items += expr()
                        skipWs()
                        if (peek() == ':') {
                            if (values.size != items.size - 1) fail("#( ) の中で、値だけのものと、キー: 値 を混ぜることはできません")
                            pos++
                            values += expr()
                            skipWs()
                        } else if (values.isNotEmpty()) fail("':' と値が必要です（#(キー: 値, …) の途中です）")
                        if (peek() != ',') break
                        pos++
                    }
                }
                if (peek() != ')') fail("')' が必要です")
                depth--
                pos++
                // #(k: v, …) … (#(k, …), #(v, …)) ~ Dict.zip
                if (values.isNotEmpty()) usesDict("Dict")
                if (values.isEmpty()) NodeSeq(items)
                else NodeCall(NodeMember(NodeVar.of("Dict", null).also { it.pos = locate(at) }, "zip").also { it.pos = locate(at) },
                    listOf(NodeSeq(items), NodeSeq(values)).onEach { it.pos = locate(at) })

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
                        "var", "let", "use", "namespace", "return", "impl" -> fail("'$name' は文の先頭でのみ使えます")
                        "trait" -> traitBody()
                        "enum" -> enumBody()
                        "match" -> matchBody()
                        "super" -> superValue(pos - name.length)
                        else -> fieldRef(name) ?: importedRef(name) ?: javaClassRef(name) ?: NodeVar.of(name, typeArgs()).also { usesDict(name) }
                    }
                } else {
                    fail("予期しない文字 '${c ?: "EOF"}'")
                }
            }
        }
    }

    // ---- バッククォートなしの Java のクラス（java.lang.Integer.parseInt など）----

    /**
     * 小文字で始まる名前 first の後に .名前 が続き、その先頭の部分が Java のクラスの完全な名前になるなら、
     * クラスの参照（`java.lang.Integer` と同じ）。いちばん長く一致するものを選び、残り（.parseInt など）は普通のメンバー。
     * first が引数や let の名前なら、そちらを優先する。
     */
    private fun javaClassRef(first: String): INode? {
        if (!first[0].isLowerCase() || first.endsWith("!") || peek() != '.') return null
        if (locals.any { first in it }) return null
        val segs = mutableListOf(first)
        val ends = mutableListOf<Int>()
        var p = pos
        while (p < src.length && src[p] == '.' && src.getOrNull(p + 1)?.let { it.isLetter() || it == '_' } == true) {
            var q = p + 1
            while (q < src.length && (src[q].isLetterOrDigit() || src[q] == '_')) q++
            segs += src.substring(p + 1, q)
            ends += q
            p = q
        }
        for (k in segs.size downTo 2) {
            val name = javaClassName(segs.subList(0, k)) ?: continue
            pos = ends[k - 2]
            return NodeClassRef(name, typeArgs())
        }
        return null
    }

    /** 名前の並びが Java のクラスなら、その名前（入れ子のクラスは java.util.Map.Entry → java.util.Map$Entry）*/
    private fun javaClassName(segs: List<String>): String? {
        val dotted = segs.joinToString(".")
        if (classExists(dotted)) return dotted
        val i = segs.indexOfFirst { it[0].isUpperCase() }
        if (i >= 0 && i < segs.size - 1) {
            val nested = segs.take(i + 1).joinToString(".") + "$" + segs.drop(i + 1).joinToString("$")
            if (classExists(nested)) return nested
        }
        return null
    }

    private fun classExists(name: String): Boolean = JavaClasses.exists(name)

    /** 型の本体のメソッドの中で、フィールド名だけを書いたら self$field / it$field */
    private fun fieldRef(name: String): INode? {
        val (fields, base) = fieldCtx.lastOrNull() ?: return null
        if (name !in fields || locals.size <= base) return null
        if (locals.subList(base, locals.size).any { name in it }) return null // 引数や let が隠している
        if (peek() == '<') return null
        val subject = dollarSubject(name, pos) ?: return null
        return NodeDollar(subject, name)
    }

    /**
     * 左辺を省いた $name の左辺。まず self（self という名前の引数）を探し、
     * self がないか、self に name というフィールドや関数がなければ it（暗黙の引数）。
     * 名前を書いた引数（{ t | … } の t）は関係しない。
     */
    private fun dollarSubject(name: String, at: Int): INode? {
        val hasSelf = dollarSubjects.any { "self" in it }
        val hasIt = dollarSubjects.any { "it" in it }
        val p = locate(at)
        fun v(n: String) = NodeVar.of(n, null).also { it.pos = p }
        return when {
            hasSelf && hasIt -> NodeDollarSubject(v("self"), v("it"), name).also { it.pos = p }
            hasSelf -> v("self")
            hasIt -> v("it")
            else -> null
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

    /** '[' の後が「名前:」か「名前$名前:」か（[title: "x"]、[look$bins: 5]）。読み進めない */
    private fun isCopyLiteral(): Boolean {
        val start = pos
        pos++
        skipAllWs()
        var r = identifier() != null
        while (r && peek() == '$') { pos++; r = identifier() != null }
        r = r && run { skipAllWs(); peek() == ':' }
        pos = start
        return r
    }

    /** [名前: 値, 名前$名前: 値, …] … レコードのコピー。a$b: v は、a の中のレコードの b を置き換える */
    private fun copyLiteral(type: INode?): INode {
        val at = pos
        pos++ // '['
        depth++
        val fields = LinkedHashMap<String, Any>() // 値の式か、入れ子の LinkedHashMap
        while (true) {
            skipWs()
            val path = mutableListOf(identifier() ?: fail("フィールド名が必要です"))
            while (peek() == '$') { pos++; path += identifier() ?: fail("フィールド名が必要です") }
            var group = fields
            for (seg in path.dropLast(1)) {
                @Suppress("UNCHECKED_CAST")
                group = group.getOrPut(seg) { LinkedHashMap<String, Any>() } as? LinkedHashMap<String, Any>
                    ?: fail("フィールド名が重複しています: ${path.joinToString("$")}")
            }
            if (path.last() in group) fail("フィールド名が重複しています: ${path.joinToString("$")}")
            skipWs()
            if (peek() != ':') fail("':' が必要です")
            pos++
            skipAllWs()
            group[path.last()] = expr()
            skipWs()
            if (peek() == ',') { pos++; continue }
            break
        }
        if (peek() != ']') fail("']' が必要です")
        depth--
        pos++
        return copyNode(type, fields, locate(at))
    }

    private fun copyNode(type: INode?, fields: Map<String, Any>, at: SourcePos): NodeCopy {
        @Suppress("UNCHECKED_CAST")
        val fs = fields.map { (name, v) ->
            name to (v as? INode ?: NodeNestedCopy(copyNode(null, v as Map<String, Any>, at)).also { it.pos = at })
        }
        return NodeCopy(type, fs).also { it.pos = at }
    }

    // primary = ... | '[' フィールド (',' フィールド)* ']'
    // フィールド = ('impl' '<' trait '>')? NAME '@' 型
    private fun recordType(variant: Boolean = false): INode {
        pos++ // '['
        depth++ // 角括弧の中は改行を許可
        val fields = mutableListOf<Pair<String, INode>>()
        val impls = mutableListOf<Pair<INode, String>>()
        val implArgs = mutableListOf<List<TypeExpr>>()
        skipWs()
        val empty = peek() == ']' // [] <- U[…]
        while (!empty) {
            skipWs()
            var name = identifier() ?: fail("フィールド名が必要です")
            if (name == "impl") {
                // impl<Trait> x@型 … trait のメンバー x を、このフィールドで実装する
                skipWs()
                if (peek() != '<') fail("impl の後には <trait> が必要です（例: impl<T> x@Int）")
                pos++
                skipAllWs()
                val (trait, args) = traitRef()
                skipAllWs()
                if (peek() != '>') fail("'>' が必要です")
                pos++
                skipWs()
                name = identifier() ?: fail("フィールド名が必要です")
                impls += trait to name
                implArgs += args
            }
            if (name in keywords) fail("'$name' はフィールド名にできません")
            if (fields.any { it.first == name }) fail("フィールド名が重複しています: $name")
            skipWs()
            if (peek() != '@') fail("'@' で型を指定してください")
            pos++
            skipWs()
            val at = pos
            fields += name to NodeTypeExpr(typeExpr()).also { it.pos = locate(at) }
            skipWs()
            if (peek() == ',') { pos++; continue }
            break
        }
        if (peek() != ']') fail("']' が必要です")
        depth--
        pos++ // ']'
        skipWs()
        val parent = if (src.startsWith("<-", pos)) parentRef(fields.map { it.first }) else null
        if (empty && parent == null) fail("フィールド名が必要です")
        skipWs()
        val body = if (peek() == '{') typeBody(fields.map { it.first }.toSet(), variant || parent != null) else null
        body?.children?.filterIsInstance<NodeImpl>()?.filter { (it.trait as? NodeVar)?.name == "Hash" }?.let { hs ->
            if (hs.size > 1 && hs.any { it.auto }) fail(if (hs.all { it.auto }) "AutoHash を2回書いています" else "Hash と AutoHash は、どちらか片方だけを実装してください")
        }
        return NodeRecordType(fields, body, impls, implArgs, parent)
    }

    /** <- U[式, …] … 式には、この型のフィールドの名前を使える */
    private fun parentRef(fields: List<String>): ParentRef {
        pos += 2 // "<-"
        skipAllWs()
        val at = pos
        val (type, typeArgs) = traitRef()
        if (peek() != '[') fail("親の型の後に、[ ] で囲んだ引数が必要です（例: <- U[a, b]）")
        pos++
        depth++
        val args = mutableListOf<INode>()
        locals += fields.toMutableSet()
        dollarSubjects += emptySet<String>()
        superCtx += false
        try {
            skipWs()
            while (peek() != ']') {
                args += expr()
                skipWs()
                if (peek() == ',') { pos++; skipWs(); continue }
                if (peek() != ']') fail("']' が必要です")
            }
        } finally {
            locals.removeAt(locals.size - 1)
            dollarSubjects.removeAt(dollarSubjects.size - 1)
            superCtx.removeAt(superCtx.size - 1)
        }
        depth--
        pos++
        fun <T : INode> T.at() = also { it.pos = locate(at) }
        // { a, b | 引数を SuperArgs にする }
        val result = if (args.isEmpty()) NodeConst(SuperArgs(emptyList())).at() else NodeCall(NodeConst(SuperArgsFn(args.size)).at(), args).at()
        val names = fields.ifEmpty { listOf("\$none") }
        var fn = NodeFunction(NodeBlock(listOf(result)).at(), CakeArgument.Single(names.last())).at()
        for (n in names.dropLast(1).asReversed()) fn = NodeFunction(NodeBlock(listOf(fn)).at(), CakeArgument.Single(n)).at()
        fn.arity = names.size
        return ParentRef(type, typeArgs, args, fn)
    }

    // ---- 型 ----
    //   型   = 単項 ('->' 型)?            右結合: A -> B -> C = A -> (B -> C)
    //   単項 = 名前 '!'                   型引数（T!）
    //        | 名前 ('.' 名前)* ('<' 型 (',' 型)* '>')?
    //        | '(' 型 ')'
    //        | 単項 '?'                 Maybe<型>
    //        | '`' クラス名 '`'

    /** '@' 型 があれば読む（let の型注釈、引数の型注釈） */
    private fun annotation(): TypeExpr? {
        if (peek() != '@') return null
        pos++
        skipWs()
        val t = typeExpr()
        skipWs()
        return t
    }

    private fun typeExpr(): TypeExpr {
        val at = pos
        val inline = inlineMark()
        val left = typeUnary()
        skipWs()
        if (src.startsWith("->", pos)) {
            pos += 2
            skipAllWs()
            return TypeExpr.Fn(left, typeExpr(), locate(at), inline)
        }
        if (inline) fail("inline は、関数の引数の型に付けます（inline (A -> B) -> C）")
        return left
    }

    private fun typeUnary(): TypeExpr {
        val at = pos
        var t = typeAtom()
        while (peek() == '?') { pos++; t = TypeExpr.Name(listOf("Maybe"), listOf(t), false, locate(at)) } // T? … Maybe<T>
        return t
    }

    private fun typeAtom(): TypeExpr {
        val at = pos
        return when (peek()) {
            '(' -> {
                pos++
                skipAllWs()
                val t = typeExpr()
                skipAllWs()
                if (peek() != ')') fail("')' が必要です")
                pos++
                t
            }
            '`' -> TypeExpr.JClass(backtickText("クラス名"), locate(at))
            else -> {
                val first = identifier() ?: fail("型が必要です")
                if (first.endsWith("!")) return TypeExpr.Name(listOf(first.dropLast(1)), emptyList(), true, locate(at))
                val path = mutableListOf(first)
                while (peek() == '.' && src.getOrNull(pos + 1)?.let { it.isLetter() || it == '_' } == true) {
                    pos++
                    path += identifier()!!.also { if (it.endsWith("!")) fail("型引数 $it は単独で書いてください") }
                }
                // java.util.List のような、小文字で始まる Java のクラスの完全な名前
                if (path.size >= 2 && path[0][0].isLowerCase()) javaClassName(path)?.let { return TypeExpr.JClass(it, locate(at)) }
                // use で取り込んだクラス（Map.Entry のような入れ子も）
                importedClass(path[0])?.let { c ->
                    val full = (listOf(c) + path.drop(1)).joinToString("$")
                    if (!JavaClasses.isPublic(full)) { pos = at; fail("クラスが見つかりません: ${path.joinToString(".")}") }
                    return TypeExpr.JClass(full, locate(at))
                }
                if (path.size == 1) usesBox(first)
                TypeExpr.Name(path, typeArgList(), false, locate(at))
            }
        }
    }

    /** '<' 型 (',' 型)* '>'。なければ空 */
    private fun typeArgList(): List<TypeExpr> {
        val args = mutableListOf<TypeExpr>()
        if (peek() == '<' && src.getOrNull(pos + 1) != '-') {
            pos++
            while (true) {
                skipAllWs()
                args += typeExpr()
                skipAllWs()
                if (peek() == ',') { pos++; continue }
                break
            }
            if (peek() != '>') fail("'>' が必要です")
            pos++
        }
        return args
    }

    private fun number(): INode {
        val start = pos
        while (peek()?.isDigit() == true) pos++
        // '.' の後に数字が続くときだけ小数とみなす
        if (peek() == '.' && pos + 1 < src.length && src[pos + 1].isDigit()) {
            pos++
            while (peek()?.isDigit() == true) pos++
            val text = src.substring(start, pos)
            if (suffix('f')) return NodeConst(text.toFloat()) // 1.5f
            return NodeConst(text.toDouble())
        }
        val text = src.substring(start, pos)
        if (suffix('f')) return NodeConst(text.toFloat())
        if (suffix('L')) return NodeConst(text.toLongOrNull() ?: fail("Longの範囲外です: $text")) // 10L
        return NodeConst(text.toIntOrNull() ?: fail("Intの範囲外です: $text"))
    }

    /** 数の直後の L / f（その後に名前が続かないとき）*/
    private fun suffix(c: Char): Boolean {
        if (peek() != c || src.getOrNull(pos + 1)?.let { it.isLetterOrDigit() || it == '_' } == true) return false
        pos++
        return true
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
        fixedPos?.let { return it }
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
        throw CakeError("パースエラー: $msg", locate(pos))

}