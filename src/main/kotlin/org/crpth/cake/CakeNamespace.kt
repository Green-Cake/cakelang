package org.crpth.cake

import org.crpth.cake.node.INode
import org.crpth.cake.node.evalAt
import org.crpth.cake.type.CakeType

class CakeNamespace(
    private val fullNameOf: () -> String,
    parent: Scope,
    self: Any? = null   // 型に付く namespace では、その型
) {
    val fullName: String get() = fullNameOf()
    val scope = Scope(parent).also { if (parent.fixed != null) it.fixNames() }
    var validate: ((Set<String>) -> Unit)? = null
    /** 継承した型の namespace なら、親の型のもの（ここにないメンバーを探す）*/
    var parentNs: CakeNamespace? = null
    /** 本体を実行するランタイム。null なら、最初に使ったもの（ほかのランタイムと共有する namespace では、持ち主を決めておく）*/
    var owner: CakeRuntime? = null
    private val pending = ArrayDeque<INode>()
    @Volatile var initializing = false
        private set
    @Volatile private var ready = true

    init {
        if (self != null) scope.declare("Self", Variable(false, CakeRuntime.typeOf(self), self))
    }

    fun add(body: INode) { ready = false; pending.addLast(body) }

    // なければ null
    fun find(r: CakeRuntime, member: String, typeArgs: List<CakeType> = emptyList()): Any? {
        initialize(r)
        return scope.findLocal(member)?.getValue(typeArgs) ?: parentNs?.find(r, member, typeArgs)
    }

    fun tryGet(r: CakeRuntime, member: String, typeArgs: List<CakeType> = emptyList()): Any? = find(r, member, typeArgs)

    fun get(r: CakeRuntime, member: String, typeArgs: List<CakeType> = emptyList()): Any =
        tryGet(r, member, typeArgs) ?: throw RuntimeException("$fullName に '$member' はありません")

    fun initialize(user: CakeRuntime) {
        val r = owner ?: user
        if (!ready) synchronized(r) { initializeNow(r) } // ほかのスレッドが初期化していれば、終わるのを待つ
    }

    private fun initializeNow(r: CakeRuntime) {
        if (initializing || pending.isEmpty()) return // 初期化中の自己参照では再入しない
        initializing = true
        scope.prefix = "$fullName."
        val saved = r.scope
        r.scope = scope
        try {
            while (pending.isNotEmpty()) pending.removeFirst().evalAt(r)
            validate?.invoke(scope.localNames())
        } finally {
            r.scope = saved
            initializing = false
            ready = pending.isEmpty()
        }
    }

    override fun toString() = "namespace $fullName"
}