package org.crpth.cake.type

import org.crpth.cake.CakeParser
import org.crpth.cake.CakeRuntime
import org.crpth.cake.Scope
import org.crpth.cake.node.NodeRecordType
import org.crpth.cake.node.NodeBlock
import org.crpth.cake.node.NodeImpl
import org.crpth.cake.node.NodeTrait
import org.crpth.cake.node.NodeVar
import org.crpth.cake.node.NodeVarDecl
import org.crpth.cake.seqOf

/**
 * 組み込みの trait Seq:
 *
 *   let Seq: trait {
 *       let iterator@Self -> Unit -> Maybe<_>   // 呼ぶたびに次の Maybe.Value か、終わりの Maybe.Null を返す関数を作る
 *       …                                       // map や size など、残りはすべて既定の実装（SeqOps と namespace Seq）
 *   }
 *
 * 実装した型の値は JVM でも ISeq になる。既定の実装は写さずに、x$map のときに Seq の namespace から引く
 * （フィールドの名前と重なってもよく、あとから namespace Seq に足した関数も使える）。
 */
class SeqTrait(private val rt: CakeRuntime, scope: Scope) : CakeTrait(rt, scope, node) {

    init { name = NAME }

    /** 並べて使うランタイム（CakeSession など）が足したメンバーは、そのランタイムだけのもの。ほかは元のランタイムのものを使う */
    override fun namespace(runtime: CakeRuntime) = if (runtime === rt || !runtime.guest) super.namespace(runtime) else runtime.seqNamespace

    internal val sharedNamespace get() = super.namespace(rt).also { it.owner = rt }

    override val defaults: List<String>
        get() = namespace(rt).scope.localNames().filter { it != "Self" && it !in abstracts }

    /** Seq の値、実装したレコード、配列、範囲、Java の Collection を受け取る */
    override fun coerce(v: Any): Any? = seqOf(v)

    /** 型 t が Seq を実装していれば、既定の実装 member */
    fun defaultFor(t: CakeType, member: String): Any? =
        if (t is CakeTypeObject && t.implements(this)) (t.runtime ?: rt).let { namespace(it).find(it, member) } else null

    companion object {
        const val NAME = "Seq"
        val node: NodeTrait by lazy {
            (CakeParser("let Seq: trait {\n    let iterator@Self -> Unit -> Maybe<_>\n}\n", "<builtin Seq>").parse().children.single() as NodeVarDecl).init as NodeTrait
        }

        /** レコードの定義に @Seq { … } か impl<Seq> があるか（JVM のクラスが ISeq を実装するか）*/
        fun isSeqRecord(n: NodeRecordType?): Boolean {
            if (n == null) return false
            fun seq(t: Any) = t is NodeVar && t.name == NAME
            return n.impls.any { seq(it.first) } || (n.body as? NodeBlock)?.children.orEmpty().any { it is NodeImpl && seq(it.trait) }
        }
    }
}
