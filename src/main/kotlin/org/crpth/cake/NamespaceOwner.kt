package org.crpth.cake

interface NamespaceOwner {
    fun namespace(runtime: CakeRuntime): CakeNamespace
}