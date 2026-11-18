package org.crpth.cake

import org.crpth.cake.node.NodeBlock
import org.crpth.cake.node.evalAt

class CakeNamespace(
    private val fullNameOf: () -> String,
    parent: Scope,
    self: Any? = null   // 型に付く namespace では、その型
) {
    val fullName: String get() = fullNameOf()
    val scope = Scope(parent)
    var validate: ((Set<String>) -> Unit)? = null
    private val pending = ArrayDeque<NodeBlock>()
    private var initializing = false

    init {
        if (self != null) scope.declare("Self", Variable(false, CakeRuntime.typeOf(self), self))
    }

    fun add(body: NodeBlock) { pending.addLast(body) }

    // なければ null
    fun find(r: CakeRuntime, member: String): Any? {
        initialize(r)
        return scope.findLocal(member)?.value
    }

    fun get(r: CakeRuntime, member: String): Any =
        find(r, member) ?: throw RuntimeException("$fullName に '$member' はありません")

    private fun initialize(r: CakeRuntime) {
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
        }
    }

    override fun toString() = "namespace $fullName"
}