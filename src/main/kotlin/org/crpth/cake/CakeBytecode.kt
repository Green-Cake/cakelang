package org.crpth.cake

import org.crpth.cake.node.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream

// ============================================================
// Cake バイトコード
//
//   ファイル = マジック "CAKE"(4バイト) + バージョン(1バイト) + ノード
//   ノード   = NodeSymbol のバイトコード(1バイト) + NodeSymbol.kinds に従った中身
//
// バイトコードの値は NodeSymbol の先頭の数字(0..255)だけで決まる。
// 各ノードクラスの getSymbolByte() は NodeSymbol.XXX.byte を返すだけにしてあるので、
// 振り直したいときはここだけ変更すればよい（重複すると起動時にエラーになる）。
// ============================================================

/** ノードの中身を構成する部品の種類。NodeSymbol.kinds に並べてノードの構造を表す */
enum class SlotKind {
    NODE,               // ノード1つ（再帰）
    NODE_LIST,          // ノードのリスト
    NODE_LIST_OR_NULL,  // ノードのリスト、または null
    STRING,
    STRING_OR_NULL,
    STRING_LIST,
    BOOLEAN,
    CONST,              // 定数（Int / Double / String / Boolean）
    NAMED_NODE_LIST,     // 名前つきノードのリスト（List<Pair<String, INode>>）
    NODE_OR_NULL
}

// ---- NodeSymbol の定義で使う道具 ----

private val NODE_PAIR = listOf(SlotKind.NODE, SlotKind.NODE)

// ノードを List<Any?> に分解する関数を、型つきで書けるようにする
private inline fun <reified T : INode> decomposer(crossinline f: (T) -> List<Any?>): (INode) -> List<Any?> =
    { n -> f(n as T) }

// 分解された値を元の型に戻す
@Suppress("UNCHECKED_CAST") private fun Any?.node() = this as INode
@Suppress("UNCHECKED_CAST") private fun Any?.nodes() = this as List<INode>
@Suppress("UNCHECKED_CAST") private fun Any?.nodesOrNull() = this as List<INode>?
private fun Any?.str() = this as String
private fun Any?.strOrNull() = this as String?
@Suppress("UNCHECKED_CAST") private fun Any?.strs() = this as List<String>
@Suppress("UNCHECKED_CAST") private fun Any?.named() = this as List<Pair<String, INode>>
private fun Any?.bool() = this as Boolean
private fun Any?.nodeOrNull() = this as INode?

/**
 * ノードの種類ごとに、バイトコードと構造を記録する。
 *   code      … バイトコード（0..255）
 *   kinds     … 中身の部品の並び
 *   decompose … ノード → 部品の値のリスト（kinds と同じ並び）
 *   build     … 部品の値のリスト → ノード
 */
enum class NodeSymbol(
    code: Int,
    val kinds: List<SlotKind>,
    val decompose: (INode) -> List<Any?>,
    val build: (List<Any?>) -> INode
) {
    // ---- 定数・ブロック・関数 ----
    CONST(0x01, listOf(SlotKind.CONST),
        decomposer<NodeConst> { listOf(it.value) },
        { v -> NodeConst(v[0]!!) }),

    BLOCK(0x02, listOf(SlotKind.NODE_LIST),
        decomposer<NodeBlock> { listOf(it.children) },
        { v -> NodeBlock(v[0].nodes()) }),

    FUNCTION(0x03, listOf(SlotKind.NODE, SlotKind.STRING_OR_NULL),
        decomposer<NodeFunction> { listOf(it.block, it.param) },
        { v -> NodeFunction(v[0] as NodeBlock, v[1].strOrNull()) }),

    CALL(0x04, listOf(SlotKind.NODE, SlotKind.NODE_LIST),
        decomposer<NodeCall> { listOf(it.target, it.args) },
        { v -> NodeCall(v[0].node(), v[1].nodes()) }),

    NAMESPACE(0x05, listOf(SlotKind.STRING, SlotKind.NODE),
        decomposer<NodeNamespace> { listOf(it.name, it.body) },
        { v -> NodeNamespace(v[0].str(), v[1] as NodeBlock) }),

    RETURN(0x06, listOf(SlotKind.NODE_OR_NULL),
        decomposer<NodeReturn> { listOf(it.value) },
        { v -> NodeReturn(v[0].nodeOrNull()) }),

    // ---- 変数 ----
    VAR_DECL(0x10, listOf(SlotKind.STRING, SlotKind.BOOLEAN, SlotKind.NODE),
        decomposer<NodeVarDecl> { listOf(it.name, it.mutable, it.init) },
        { v -> NodeVarDecl(v[0].str(), v[1].bool(), v[2].node()) }),

    VAR(0x11, listOf(SlotKind.STRING, SlotKind.BOOLEAN),
        decomposer<NodeVar> { listOf(it.name) },
        { v -> NodeVar(v[0].str(), v[1].bool())}),

    ASSIGN(0x12, listOf(SlotKind.STRING, SlotKind.NODE),
        decomposer<NodeAssign> { listOf(it.name, it.valueNode) },
        { v -> NodeAssign(v[0].str(), v[1].node()) }),

    // ---- 四則演算 ----
    PLUS(0x20, NODE_PAIR,
        decomposer<NodePlus> { listOf(it.left, it.right) },
        { v -> NodePlus(v[0].node(), v[1].node()) }),

    MINUS(0x21, NODE_PAIR,
        decomposer<NodeMinus> { listOf(it.left, it.right) },
        { v -> NodeMinus(v[0].node(), v[1].node()) }),

    TIMES(0x22, NODE_PAIR,
        decomposer<NodeTimes> { listOf(it.left, it.right) },
        { v -> NodeTimes(v[0].node(), v[1].node()) }),

    DIV(0x23, NODE_PAIR,
        decomposer<NodeDiv> { listOf(it.left, it.right) },
        { v -> NodeDiv(v[0].node(), v[1].node()) }),

    MOD(0x24, NODE_PAIR,
        decomposer<NodeMod> { listOf(it.left, it.right) },
        { v -> NodeMod(v[0].node(), v[1].node()) }),

    QUESTION(0x25, NODE_PAIR,
        decomposer<NodeQuestion> { listOf(it.left, it.right) },
        { v -> NodeQuestion(v[0].node(), v[1].node()) }),

    // ---- 比較演算 ----
    EQ(0x30, NODE_PAIR,
        decomposer<NodeEq> { listOf(it.left, it.right) },
        { v -> NodeEq(v[0].node(), v[1].node()) }),

    NEQ(0x31, NODE_PAIR,
        decomposer<NodeNeq> { listOf(it.left, it.right) },
        { v -> NodeNeq(v[0].node(), v[1].node()) }),

    LT(0x32, NODE_PAIR,
        decomposer<NodeLt> { listOf(it.left, it.right) },
        { v -> NodeLt(v[0].node(), v[1].node()) }),

    GT(0x33, NODE_PAIR,
        decomposer<NodeGt> { listOf(it.left, it.right) },
        { v -> NodeGt(v[0].node(), v[1].node()) }),

    LE(0x34, NODE_PAIR,
        decomposer<NodeLe> { listOf(it.left, it.right) },
        { v -> NodeLe(v[0].node(), v[1].node()) }),

    GE(0x35, NODE_PAIR,
        decomposer<NodeGe> { listOf(it.left, it.right) },
        { v -> NodeGe(v[0].node(), v[1].node()) }),

    // ---- タプル・オブジェクト・分解 ----
    TUPLE(0x40, listOf(SlotKind.NODE_LIST),
        decomposer<NodeTuple> { listOf(it.items) },
        { v -> NodeTuple(v[0].nodes()) }),

    RECORD_TYPE(0x41, listOf(SlotKind.NAMED_NODE_LIST, SlotKind.NODE_OR_NULL),
        decomposer<NodeRecordType> { listOf(it.fields, it.body) },
        { v -> NodeRecordType(v[0].named(), v[1] as NodeBlock?) }),

    MEMBER(0x42, listOf(SlotKind.NODE, SlotKind.STRING, SlotKind.NODE_LIST_OR_NULL),
        decomposer<NodeMember> { listOf(it.target, it.name, it.typeArgNodes) },
        { v -> NodeMember(v[0].node(), v[1].str(), v[2].nodesOrNull()) }),

    DESTRUCTURE(0x43, listOf(SlotKind.STRING_LIST, SlotKind.BOOLEAN, SlotKind.NODE),
        decomposer<NodeDestructure> { listOf(it.names, it.mutable, it.init) },
        { v -> NodeDestructure(v[0].strs(), v[1].bool(), v[2].node()) }),

    DOLLAR(0x44, listOf(SlotKind.NODE, SlotKind.STRING, SlotKind.NODE_LIST_OR_NULL),
        decomposer<NodeDollar> { listOf(it.target, it.name, it.typeArgNodes) },
        { v -> NodeDollar(v[0].node(), v[1].str(), v[2].nodesOrNull()) }),

    // ---- Kotlin / Java 連携・use・合成 ----
    CLASS_REF(0x50, listOf(SlotKind.STRING, SlotKind.NODE_LIST_OR_NULL),
        decomposer<NodeClassRef> { listOf(it.className, it.paramNodes) },
        { v -> NodeClassRef(v[0].str(), v[1].nodesOrNull()) }),

    USE(0x51, listOf(SlotKind.STRING),
        decomposer<NodeUse> { listOf(it.path) },
        { v -> NodeUse(v[0].str()) }),

    COMPOSE(0x52, NODE_PAIR,
        decomposer<NodeCompose> { listOf(it.left, it.right) },
        { v -> NodeCompose(v[0].node(), v[1].node()) }),

    GETTER(0x53, NODE_PAIR,
        decomposer<NodeGetter> { listOf(it.left, it.right) },
        { v -> NodeGetter(v[0].node(), v[1].node()) }),

    LIST(0x54, listOf(SlotKind.NODE_LIST),
        decomposer<NodeList> { listOf(it.items) },
        { v -> NodeList(v[0].nodes()) });
    ;

    val byte: Byte = code.toByte()

    init {
        require(code in 0..0xFF) { "$name: バイトコードは 0..255 で指定してください: $code" }
    }

    companion object {
        private val table: Map<Byte, NodeSymbol> = entries.associateBy { it.byte }

        init {
            val dup = entries.groupBy { it.byte }.filterValues { it.size > 1 }
            require(dup.isEmpty()) {
                "バイトコードが重複しています: " +
                        dup.entries.joinToString { (b, es) -> "0x%02X=%s".format(b, es.joinToString("/")) }
            }
        }

        fun of(byte: Byte): NodeSymbol =
            table[byte] ?: throw RuntimeException("未知のバイトコードです: 0x%02X".format(byte))
    }
}

object CakeBytecode {

    private val MAGIC = byteArrayOf(0x43, 0x41, 0x4B, 0x45) // "CAKE"
    private const val VERSION = 1
    private val currentFile = ThreadLocal<String>()

    /** ソース → バイトコード（コンパイル） */
    fun compile(source: InputStream, name: String = "<input>"): ByteArray =
        encode(CakeParser(source, name).parse(), name)

    /** ノード木 → バイトコード */
    fun encode(node: INode, file: String = "<bytecode>"): ByteArray {
        val buf = ByteArrayOutputStream()
        val out = DataOutputStream(buf)
        out.write(MAGIC)
        out.writeByte(VERSION)
        writeString(out, file)   // ← 追加
        writeNode(out, node)
        out.flush()
        return buf.toByteArray()
    }

    /** バイトコード → ノード木 */
    fun decode(bytes: ByteArray): INode {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        try {
            val magic = ByteArray(MAGIC.size)
            input.readFully(magic)
            if (!magic.contentEquals(MAGIC)) throw RuntimeException("Cake のバイトコードではありません")
            val version = input.readUnsignedByte()
            if (version != VERSION) throw RuntimeException("バイトコードのバージョンが違います: $version（対応: $VERSION）")
            val file = readString(input)
            currentFile.set(file)
            try {
                val node = readNode(input)
                if (input.available() > 0) throw RuntimeException("バイトコードの末尾に余計なデータがあります")
                return node
            } finally {
                currentFile.remove()
            }
        } catch (e: EOFException) {
            throw RuntimeException("バイトコードが途中で終わっています")
        }
    }

    fun decode(input: InputStream): INode = decode(input.readBytes())

    // ---------- 書き込み ----------

    private fun writeNode(out: DataOutputStream, node: INode) {
        val sym = NodeSymbol.of(node.getSymbolByte())
        val values = try {
            sym.decompose(node)
        } catch (e: ClassCastException) {
            throw RuntimeException("${node::class.simpleName} の getSymbolByte() が ${sym.name} を返していますが、構造が合いません")
        }
        check(values.size == sym.kinds.size) { "${sym.name}: kinds と decompose の個数が合いません" }
        out.writeByte(sym.byte.toInt())
        writePos(out, node.pos)   // ← 追加
        for ((kind, value) in sym.kinds.zip(values)) writeValue(out, kind, value)
    }

    private fun writeValue(out: DataOutputStream, kind: SlotKind, v: Any?) {
        when (kind) {
            SlotKind.NODE -> writeNode(out, v as INode)
            SlotKind.NODE_LIST -> writeNodes(out, v as List<*>)
            SlotKind.NODE_LIST_OR_NULL -> writeOptional(out, v) { writeNodes(out, it as List<*>) }
            SlotKind.STRING -> writeString(out, v as String)
            SlotKind.STRING_OR_NULL -> writeOptional(out, v) { writeString(out, it as String) }
            SlotKind.STRING_LIST -> {
                val list = v as List<*>
                out.writeInt(list.size)
                for (s in list) writeString(out, s as String)
            }
            SlotKind.BOOLEAN -> out.writeBoolean(v as Boolean)
            SlotKind.CONST -> writeConst(out, v)
            SlotKind.NAMED_NODE_LIST -> {
                val list = v as List<*>
                out.writeInt(list.size)
                for (p in list) {
                    p as Pair<*, *>
                    writeString(out, p.first as String)
                    writeNode(out, p.second as INode)
                }
            }
            SlotKind.NODE_OR_NULL -> writeOptional(out, v) { writeNode(out, it as INode) }
        }
    }

    private fun writeNodes(out: DataOutputStream, list: List<*>) {
        out.writeInt(list.size)
        for (n in list) writeNode(out, n as INode)
    }

    private inline fun writeOptional(out: DataOutputStream, v: Any?, body: (Any) -> Unit) {
        if (v == null) {
            out.writeBoolean(false)
        } else {
            out.writeBoolean(true)
            body(v)
        }
    }

    private fun writeString(out: DataOutputStream, s: String) {
        val bytes = s.toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
    }

    // 定数は 種類(1バイト) + 値
    private fun writeConst(out: DataOutputStream, v: Any?) {
        when (v) {
            is Int -> { out.writeByte(0); out.writeInt(v) }
            is Double -> { out.writeByte(1); out.writeDouble(v) }
            is String -> { out.writeByte(2); writeString(out, v) }
            is Boolean -> { out.writeByte(3); out.writeBoolean(v) }
            else -> throw RuntimeException("コンパイルできない定数です: $v")
        }
    }

    private fun writeVarInt(out: DataOutputStream, n: Int) {
        var v = n
        while (v >= 0x80) { out.writeByte((v and 0x7F) or 0x80); v = v ushr 7 }
        out.writeByte(v)
    }

    private fun readVarInt(input: DataInputStream): Int {
        var result = 0
        var shift = 0
        while (true) {
            val b = input.readUnsignedByte()
            result = result or ((b and 0x7F) shl shift)
            if (b < 0x80) return result
            shift += 7
            if (shift > 28) throw RuntimeException("バイトコードが壊れています")
        }
    }

    private fun writePos(out: DataOutputStream, pos: SourcePos?) {
        if (pos == null) { writeVarInt(out, 0); return } // 行 0 は「位置なし」
        writeVarInt(out, pos.line)
        writeVarInt(out, pos.col)
    }

    private fun readPos(input: DataInputStream): SourcePos? {
        val line = readVarInt(input)
        if (line == 0) return null
        return SourcePos(currentFile.get() ?: "<bytecode>", line, readVarInt(input))
    }

    // ---------- 読み込み ----------

    private fun readNode(input: DataInputStream): INode {
        val sym = NodeSymbol.of(input.readByte())
        val pos = readPos(input)  // ← 追加
        val values = sym.kinds.map { readValue(input, it) }
        return sym.build(values).also { it.pos = pos }
    }


    private fun readValue(input: DataInputStream, kind: SlotKind): Any? = when (kind) {
        SlotKind.NODE -> readNode(input)
        SlotKind.NODE_LIST -> readNodes(input)
        SlotKind.NODE_LIST_OR_NULL -> if (input.readBoolean()) readNodes(input) else null
        SlotKind.STRING -> readString(input)
        SlotKind.STRING_OR_NULL -> if (input.readBoolean()) readString(input) else null
        SlotKind.STRING_LIST -> List(readCount(input)) { readString(input) }
        SlotKind.BOOLEAN -> input.readBoolean()
        SlotKind.CONST -> readConst(input)
        SlotKind.NAMED_NODE_LIST -> List(readCount(input)) { readString(input) to readNode(input) }
        SlotKind.NODE_OR_NULL -> if (input.readBoolean()) readNode(input) else null
    }

    private fun readNodes(input: DataInputStream): List<INode> =
        List(readCount(input)) { readNode(input) }

    private fun readString(input: DataInputStream): String {
        val bytes = ByteArray(readCount(input))
        input.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun readConst(input: DataInputStream): Any = when (val tag = input.readUnsignedByte()) {
        0 -> input.readInt()
        1 -> input.readDouble()
        2 -> readString(input)
        3 -> input.readBoolean()
        else -> throw RuntimeException("未知の定数の種類です: $tag")
    }

    // 要素数・バイト数。残りのバイト数を超えていたら壊れたデータとみなす
    private fun readCount(input: DataInputStream): Int {
        val n = input.readInt()
        if (n < 0 || n > input.available()) throw RuntimeException("バイトコードが壊れています")
        return n
    }
}