package org.crpth.cake.node

import org.crpth.cake.CakeSeq
import org.crpth.cake.ISeq
import org.crpth.cake.items
import org.crpth.cake.CakeObject
import org.crpth.cake.CakeRuntime
import org.crpth.cake.Variable
import org.crpth.cake.values

class NodeDestructure(val names: List<String>, val mutable: Boolean, val init: INode) : INode {

    companion object {
        const val NO_REST = "Seq の分解には、残りの要素を受け取る名前（_rest か _）がちょうど 1 つ必要です"
    }

    override fun eval(runtime: CakeRuntime): Any {
        val v = init.evalAt(runtime)
        if(v is ISeq && v !is CakeObject) {

            return destructList(runtime, v, names)

        } else {
            val o = v as? CakeObject ?: throw RuntimeException("分解できるのはオブジェクトだけです: $v")
            // 継承したフィールドは、分解の対象にしない（コンストラクタの引数と同じ並び）
            if (o.type.ownCount != names.size) throw RuntimeException(
                "${o.type.label} のフィールドは ${o.type.ownCount} 個ですが、名前が ${names.size} 個あります"
            )
            for ((i, n) in names.withIndex()) {
                if (n == "_") continue
                runtime.scope.declare(n, Variable(mutable, CakeRuntime.typeOf(o.values[i]), o.values[i]))
            }
            return v
        }

    }

    private fun destructList(runtime: CakeRuntime, seq: ISeq, names: List<String>): Any {

        // (a, b, _rest): 先頭の要素だけを計算し、残りは計算しない
        if (names.last().startsWith('_') && !names.first().startsWith('_')) {
            val k = names.size - 1
            seq.take(k).forEachIndexed { i, x -> runtime.scope.declare(names[i], Variable(mutable, CakeRuntime.typeOf(x), x)) }
            if (names.last().length != 1) {
                val rest = seq.slice(k, -1)
                runtime.scope.declare(names.last().drop(1), Variable(mutable, CakeRuntime.typeOf(rest), rest))
            }
            return seq
        }

        val list = CakeSeq(seq.items())

        when {
            names.first().startsWith('_') -> {

                if(names.last().startsWith('_'))
                    throw RuntimeException(NO_REST)

                val remain = CakeSeq(list.list.dropLast(names.size-1))

                if(names.first().length != 1)
                    runtime.scope.declare(names.first().drop(1), Variable(mutable, CakeRuntime.typeOf(remain), remain))

                list.list.takeLast(names.size-1).forEachIndexed { index, any ->
                    runtime.scope.declare(names[index + 1], Variable(mutable, CakeRuntime.typeOf(any), any))
                }

            }
            else -> {

                if(names.count { it.startsWith('_') } != 1)
                    throw RuntimeException(NO_REST)
                if(list.list.size < names.size - 1)
                    throw RuntimeException("分解する名前が ${names.size - 1} 個ありますが、要素は ${list.list.size} 個です")

                val i = names.indexOfFirst { it.startsWith('_') }

                val firstName = names.take(i)
                val restName = names.first{ it.startsWith('_') }.drop(1)
                val lastSize = names.size - i - 1
                val lastName = names.takeLast(lastSize)

                val first = list.list.subList(0, i)
                val rest = CakeSeq(list.list.subList(i, list.list.size-lastSize))
                val last = list.list.subList(list.list.size-lastSize, list.list.size)

                first.forEachIndexed { index, any ->
                    runtime.scope.declare(firstName[index], Variable(mutable, CakeRuntime.typeOf(any), any))
                }

                if(restName.isNotEmpty()) {
                    runtime.scope.declare(restName, Variable(mutable, CakeRuntime.typeOf(rest), rest))
                }

                last.forEachIndexed { index, any ->
                    runtime.scope.declare(lastName[index], Variable(mutable, CakeRuntime.typeOf(any), any))
                }

            }
        }



        return seq

    }

}