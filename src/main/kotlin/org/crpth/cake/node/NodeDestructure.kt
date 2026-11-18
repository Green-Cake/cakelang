package org.crpth.cake.node

import org.crpth.cake.CakeList
import org.crpth.cake.CakeObject
import org.crpth.cake.CakeRuntime
import org.crpth.cake.NodeSymbol
import org.crpth.cake.Variable

class NodeDestructure(val names: List<String>, val mutable: Boolean, val init: INode) : INode {

    override fun getSymbol() = NodeSymbol.DESTRUCTURE

    override fun eval(runtime: CakeRuntime): Any {
        val v = init.evalAt(runtime)
        val o = v as? CakeObject ?: throw RuntimeException("分解できるのはオブジェクトだけです: $v")

        if(v is CakeList) {

            return destructList(runtime, v, names)

        } else {
            if (o.values.size != names.size) throw RuntimeException(
                "${o.type.label} のフィールドは ${o.values.size} 個ですが、名前が ${names.size} 個あります"
            )
            for ((i, n) in names.withIndex()) {
                if (n == "_") continue
                runtime.scope.declare(n, Variable(mutable, CakeRuntime.typeOf(o.values[i]), o.values[i]))
            }
            return v
        }

    }

    private fun destructList(runtime: CakeRuntime, list: CakeList, names: List<String>): Any {

        when {
            names.first().startsWith('_') -> {

                if(names.last().startsWith('_'))
                    throw RuntimeException("Illegal destruction grammar!")

                val remain = CakeList(list.list.dropLast(names.size-1))

                if(names.first().length != 1)
                    runtime.scope.declare(names.first().drop(1), Variable(mutable, CakeRuntime.typeOf(remain), remain))

                list.list.takeLast(names.size-1).forEachIndexed { index, any ->
                    runtime.scope.declare(names[index + 1], Variable(mutable, CakeRuntime.typeOf(any), any))
                }

            }
            names.last().startsWith('_') -> {

                val remain = CakeList(list.list.drop(names.size-1))

                if(names.last().length != 1)
                    runtime.scope.declare(names.last().drop(1), Variable(mutable, CakeRuntime.typeOf(remain), remain))

                list.list.take(names.size-1).forEachIndexed { index, any ->
                    runtime.scope.declare(names[index], Variable(mutable, CakeRuntime.typeOf(any), any))
                }

            }
            else -> throw RuntimeException("Illegal destruction grammar!")
        }

        return list

    }

}