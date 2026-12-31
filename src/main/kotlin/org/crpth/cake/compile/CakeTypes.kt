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
    class Fn(val param: TypeExpr, val result: TypeExpr, override val pos: SourcePos?) : TypeExpr()

    /** `java.lang.StringBuilder` */
    class JClass(val className: String, override val pos: SourcePos?) : TypeExpr()

    override fun toString(): String = when (this) {
        is Name -> if (isParam) "${path[0]}!"
        else path.joinToString(".") + if (args.isEmpty()) "" else args.joinToString(", ", "<", ">")
        is Fn -> (if (param is Fn) "($param)" else "$param") + " -> " + result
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
    is TypeExpr.Fn -> TypeExpr.Fn(param.substParams(map), result.substParams(map), pos)
    is TypeExpr.JClass -> this
}

/** 何でも通す型（Dyn、_ と型引数の消去先） */
val AnyType: CakeType get() = CakeRuntime.AnyType

fun TypeExpr.erase(r: CakeRuntime): CakeType = when (this) {
    is TypeExpr.Fn -> lookupType(r, listOf("Function")).let { f ->
        if (!boxes()) f else BoxingFnType(f, if (param.boxes()) param.erase(r) else null, if (result.boxes()) result.erase(r) else null)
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
        path.size == 1 && (path[0] == "Dyn" || path[0] == "_" || path[0] == "Map") -> AnyType
        else -> lookupType(r, path).let { t ->
            if (path[0] == BuiltinMaybe.NAME && t is CakeEnum) MaybeType(t, args.singleOrNull()?.erase(r) ?: AnyType) else t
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
    override val mainKey: String = "<main>"

    override fun read(key: String): Pair<String, String> =
        if (key == mainKey) name to text else File(key).let { it.name to it.readText() }

    override fun resolve(fromKey: String, path: String): String {
        val n = if (path.endsWith(".cake")) path else "$path.cake"
        val dir = if (fromKey == mainKey) baseDir else File(fromKey).parentFile
        val f = File(n).let { if (it.isAbsolute) it else File(dir, n) }
        if (!f.isFile) throw RuntimeException("use: ファイルが見つかりません: $path（探した場所: ${f.path}）")
        return f.canonicalPath
    }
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
