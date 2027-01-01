package org.crpth.cake

import org.crpth.cake.node.INode
import org.crpth.cake.node.ReturnSignal

/** Java のメソッドやコンストラクタが投げた例外 cause に、どれが投げたかの説明を付けたもの */
class JavaThrown(message: String, cause: Throwable) : RuntimeException(message, cause)

/** 実行を止めるための例外。try では受け止めない */
class StopSignal(message: String) : RuntimeException(message)

class CakeError(val reason: String, pos: SourcePos?, cause: Throwable? = null) :
    RuntimeException(reason, cause) {

    // 先頭は例外が起きた場所、以降は呼び出し元（内側から外側）
    val trace = mutableListOf<SourcePos>()

    init { if (pos != null) trace.add(pos) }

    /** 型検査で、ほかにも見つかったエラー（ファイルの中の順）*/
    val others = mutableListOf<CakeError>()
    val all: List<CakeError> get() = listOf(this) + others

    /** 人に見せる説明。1 つずつ「エラー: 」を付けて並べる */
    fun report(): String = buildString {
        for (e in all.take(MAX_ERRORS)) appendLine("エラー: ${e.message}")
        if (others.isNotEmpty()) appendLine("エラーは ${all.size} 件です" + if (all.size > MAX_ERRORS) "（はじめの $MAX_ERRORS 件を表示しました）" else "")
    }.trimEnd()

    fun addCallSite(pos: SourcePos?) {
        if (pos != null && trace.lastOrNull() != pos) trace.add(pos)
    }

    override val message: String
        get() = buildString {
            val first = trace.firstOrNull()
            append(if (first != null) "$first: $reason" else reason)
            val rest = trace.drop(1)
            for (p in rest.take(MAX_TRACE)) append("\n    at $p")
            if (rest.size > MAX_TRACE) append("\n    ... 他 ${rest.size - MAX_TRACE} 件")
        }

    companion object { 
        private const val MAX_TRACE = 12
        private const val MAX_ERRORS = 50
    }

}
