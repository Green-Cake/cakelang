package org.crpth.cake

import org.crpth.cake.func.CakeFunction
import org.crpth.cake.type.BuiltinMaybe

/** Seq と String の namespace に、Kotlin で書いたメンバーを置く */
internal object NativeLibrary {

    private fun Any.int(): Int = (this as? Number)?.toInt() ?: throw RuntimeException("Int が必要です: $this")

    /** withSeq が false なら String だけ（Seq の namespace は、ランタイムの間で共有する）*/
    fun install(rt: CakeRuntime, withSeq: Boolean = true) {
        if (withSeq) installSeq(rt)
        installString(rt)
    }

    private fun installSeq(rt: CakeRuntime) {
        val seq = CakeSeq.Type.namespace(rt).scope
        fun put(name: String, f: CakeFunction) = seq.declare(name, Variable(false, CakeRuntime.typeOf(f), f))

        for ((name, op) in SeqOps.table) put(name, SelfMethod(op.arity, op.call))

        // xs$iterator … 呼ぶたびに次の Maybe.Value か、終わりの Maybe.Null を返す関数
        put("iterator", SelfMethod(1) { a ->
            val it = SeqOps.seq(a[0]).iterator()
            func { _ -> if (it.hasNext()) BuiltinMaybe.value(it.next()) else BuiltinMaybe.nullValue }
        })

        // { b | x ~ b$add … } ~ Seq.build … Builder に足していって Seq を作る
        put("build", func { f -> CakeBuilder(Unit).also { (f as CakeFunction).run(it) }.build() })
    }

    private fun installString(rt: CakeRuntime) {
        val str = rt.classNamespace(String::class.java).scope
        fun sm(name: String, arity: Int, body: (List<Any>) -> Any) {
            val f = SelfMethod(arity, body)
            str.declare(name, Variable(false, CakeRuntime.typeOf(f), f))
        }
        sm("padEnd", 2) { a -> (a.last() as String).padEnd(a[0].int()) }
        sm("padStart", 2) { a -> (a.last() as String).padStart(a[0].int()) }
        sm("replaceAll", 3) { a -> (a.last() as String).replace(a[0].toString(), a[1].toString()) }
        sm("splitBy", 2) { a -> CakeSeq((a.last() as String).split(a[0].toString())) }
        sm("chars", 1) { a -> CakeSeq((a.last() as String).map { it.toString() }) }
    }
}
