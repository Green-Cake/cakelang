package org.crpth.cake.compile

import org.crpth.cake.*
import org.crpth.cake.node.*
import org.crpth.cake.func.*
import org.crpth.cake.type.*
import org.crpth.cake.CakeRuntime.Companion.typeOf
import java.io.File

// ============================================================
// 型の構文（ソースに書く型）と、実行時の消去
//
//   型   = 単項 ('->' 型)?            右結合: A -> B -> C = A -> (B -> C)
//   単項 = 名前 '!'                   型引数（T!、U! など）
//        | 名前 ('.' 名前)* ('<' 型 (',' 型)* '>')?
//        | '(' 型 ')'
//   引数に付ける inline: inline (A -> B) -> C（受け取った関数を、その場で実行するか、実行しない）
//        | 単項 '?'                 Maybe<型>（Int?、(Int -> Int)?）
//        | '`' クラス名 '`'
//
// let の型に T! が現れると、T はその let の型引数になる（宣言は不要）。
//   let id@T! -> T!: { x | x }
//   let f@Seq<T!> -> U! -> U!: { xs, u | u }
//
// 実行時は、型を CakeType に「消去」して、宣言・引数・フィールドの値の変換と検査に使う。
//   Int / Double / String / Bool / Unit / Seq / 型の名前 → その名前の値（CakeType）
//   A -> B                                            → Function
//   型引数 T、Dyn、Map                                 → AnyType（何でも通す）
// ============================================================

sealed class TypeExpr {
    abstract val pos: SourcePos?

    /** Int、Seq<Int>、Geo.Point、型引数 T など */
    class Name(
        val path: List<String>,
        val args: List<TypeExpr>,
        val isParam: Boolean,           // T! と書いた型引数か
        override val pos: SourcePos?,
    ) : TypeExpr()

    /** A -> B */
    class Fn(val param: TypeExpr, val result: TypeExpr, override val pos: SourcePos?, inline: Boolean = false) : TypeExpr() {
        /** inline (A -> B) -> C: 引数の関数を、その場で実行するか、実行しない */
        var inline = inline
    }

    /** `java.lang.StringBuilder` */
    class JClass(val className: String, override val pos: SourcePos?) : TypeExpr()

    override fun toString(): String = when (this) {
        is Name -> if (isParam) "${path[0]}!"
        else path.joinToString(".") + if (args.isEmpty()) "" else args.joinToString(", ", "<", ">")
        is Fn -> (if (inline) "inline " else "") + (if (param is Fn) "($param)" else "$param") + " -> " + result
        is JClass -> "`$className`"
    }
}

/** 型の中の T! の名前を、出てきた順に重複なしで集める（let の型引数になる） */
fun TypeExpr.typeParamNames(): List<String> {
    val out = LinkedHashSet<String>()
    fun walk(t: TypeExpr) {
        when (t) {
            is TypeExpr.Name -> if (t.isParam) out += t.path[0] else t.args.forEach(::walk)
            is TypeExpr.Fn -> { walk(t.param); walk(t.result) }
            is TypeExpr.JClass -> {}
        }
    }
    walk(this)
    return out.toList()
}

/** 型引数 T! を map の型に置き換える */
fun TypeExpr.substParams(map: Map<String, TypeExpr>): TypeExpr = if (map.isEmpty()) this else when (this) {
    is TypeExpr.Name -> if (isParam) map[path[0]] ?: this else if (args.isEmpty()) this
        else TypeExpr.Name(path, args.map { it.substParams(map) }, false, pos)
    is TypeExpr.Fn -> TypeExpr.Fn(param.substParams(map), result.substParams(map), pos, inline)
    is TypeExpr.JClass -> this
}

/** 何でも通す型（Dyn、_ と型引数の消去先） */
val AnyType: CakeType get() = CakeRuntime.AnyType

fun TypeExpr.erase(r: CakeRuntime): CakeType = when (this) {
    is TypeExpr.Fn -> lookupType(r, listOf("Function")).let { f ->
        if (!mayBox()) f else {
            val p = param.boxType(r)
            val v = result.boxType(r)
            if (p == null && v == null) f else BoxingFnType(f, p, v)
        }
    }
    is TypeExpr.JClass -> CakeRuntime.wrapperOf(
        try {
            Class.forName(className, false, CakeRuntime::class.java.classLoader)
        } catch (e: ClassNotFoundException) {
            throw RuntimeException("クラスが見つかりません: $className")
        }
    )
    is TypeExpr.Name -> when {
        isParam -> AnyType
        path.size == 1 && (path[0] == "Dyn" || path[0] == "_") -> AnyType
        else -> lookupType(r, path).let { t ->
            fun inner() = args.singleOrNull()?.erase(r) ?: AnyType
            when {
                path[0] == BuiltinMaybe.NAME && t is CakeEnum -> MaybeType(t, inner())
                t === BuiltinResult.current -> ResultType(inner())
                (t as? CakeEnum)?.source?.base?.boxes == true || (t as? CakeTypeObject)?.source?.boxes == true -> BoxedType(t, inner())
                else -> t
            }
        }
    }
}

private fun lookupType(r: CakeRuntime, path: List<String>): CakeType {
    var v: Any = r.scope.find(path[0])?.getValue() ?: throw RuntimeException("型が見つかりません: ${path[0]}")
    for (seg in path.drop(1)) v = resolveMember(r, v, seg, null)
    return v as? CakeType ?: throw RuntimeException("型ではありません: ${path.joinToString(".")}")
}

/** 型を値の位置に置くノード（レコードのフィールドの型、型引数 <...>） */
class NodeTypeExpr(val type: TypeExpr) : INode {
    override fun eval(r: CakeRuntime): Any = type.erase(r)
}

// ============================================================
// 型検査つきの実行（インタプリタの入口）
// ============================================================

/** 文字列のソースを main にするソースの集合（テストや REPL 用） */
class StringSourceSet(
    private val name: String,
    private val text: String,
    private val baseDir: File,
) : CakeSourceSet {
    // use するファイルと同梱のライブラリの探し方は、baseDir に name というファイルがあるときと同じ
    private val files = FileSourceSet(File(baseDir, name))
    override val mainKey: String = files.mainKey

    override fun read(key: String): Pair<String, String> = if (key == mainKey) name to text else files.read(key)
    override fun resolve(fromKey: String, path: String): String = files.resolve(fromKey, path)
}

/** 型検査をしてからファイルを実行する */
fun CakeRuntime.checkAndRunFile(file: File): Any {
    CakeTypeChecker(scope.localNames().toSet(), this).check(CakeLinker.collect(FileSourceSet(file)))
    warnings = false // 型検査で出している
    return runFile(file)
}

/** 型検査をしてから文字列のソースを実行する */
fun CakeRuntime.checkAndRunSource(text: String, name: String = "<string>"): Any {
    val program = CakeLinker.collect(StringSourceSet(name, text, baseDir))
    CakeTypeChecker(scope.localNames().toSet(), this).check(program)
    warnings = false
    return program.files[0].ast.evalAt(this)
}
