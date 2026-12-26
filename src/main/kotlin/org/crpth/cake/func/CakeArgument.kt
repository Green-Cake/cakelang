package org.crpth.cake.func

sealed interface CakeArgument {

    open val is_self: Boolean get() = false

    @JvmInline
    value class Single(val name: String) : CakeArgument {

        override val is_self get() = name == "self"

    }

    @JvmInline
    value class Destructuring(val names: List<String>) : CakeArgument {

    }

    object Void : CakeArgument

}
