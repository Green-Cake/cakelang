package org.crpth.cake

import org.crpth.cake.CakeList.Companion.EMPTY
import org.crpth.cake.node.INode
import org.crpth.cake.node.NodeBlock
import org.crpth.cake.node.NodeConst
import org.crpth.cake.node.NodeFunction
import org.crpth.cake.node.NodePlus
import org.crpth.cake.node.NodeVarDecl
import org.crpth.cake.node.evalAt
import org.crpth.cake.type.CakeType
import org.crpth.cake.type.CakeTypeObject
import org.crpth.cake.type.JavaSimpleType
import org.crpth.cake.type.boxed
import java.io.File
import java.io.InputStream
import java.util.stream.BaseStream
import java.util.stream.Stream
import kotlin.random.Random
import kotlin.streams.toList

inline fun func(crossinline block: (arg: Any)->Any) = object : CakeFunction {
    override fun run(arg: Any) = block(arg)
}

fun Any.runF(arg: Any) = (this as CakeFunction).run(arg)

class CakeRuntime(
    var baseDir: File = File("."),   // 相対パスの use の基準
    withPrelude: Boolean = true
) {

    companion object {

        inline fun <reified T> wrapClass(clazz: Class<*> = T::class.java) = JavaSimpleType(clazz)

        val IntType = wrapClass<Int>()
        val DoubleType = wrapClass<Double>()
        val StringType = wrapClass<String>()
        val BoolType = wrapClass<Boolean>()
        val FunctionType = wrapClass<CakeFunction>()
        val UnitType = wrapClass<Unit>()
        val FailType = wrapClass<Fail>()

        fun typeOf(v: Any): CakeType = when (v) {
            is Int -> IntType
            is Double -> DoubleType
            is String -> StringType
            is Boolean -> BoolType
            is CakeObject -> v.type
            is CakeFunction -> FunctionType
            is Unit -> UnitType
            is Fail -> FailType
            else -> JavaSimpleType(v::class.java)
        }

    }

    object NodePositions {
        private val map: MutableMap<INode, SourcePos> =
            java.util.Collections.synchronizedMap(java.util.WeakHashMap())

        operator fun get(node: INode): SourcePos? = map[node]
        operator fun set(node: INode, pos: SourcePos?) {
            if (pos == null) map.remove(node) else map[node] = pos
        }
    }

    var isLoadingPrelude = false
        private set

    var scope = Scope()
    val rootScope = scope   // グローバルスコープ。Class ごとの namespace の親
    private val classNamespaces = HashMap<Class<*>, CakeNamespace>()

    // 値のメンバーを探すための型
    fun memberTypeOf(v: Any): NamespaceOwner = when (v) {
        is CakeObject -> v.type
        is CakeFunction -> wrapperOf(CakeFunction::class.java)
        else -> wrapperOf(v.javaClass)
    }

    fun wrapperOf(clazz: Class<*>): JavaSimpleType = JavaSimpleType(clazz.boxed())

    fun classNamespace(clazz: Class<*>): CakeNamespace =
        classNamespaces.getOrPut(clazz.boxed()) {
            CakeNamespace({ clazz.boxed().simpleName }, rootScope, self = wrapperOf(clazz))
        }

    private val loaded = HashSet<String>()

    val out: CakeFunction = func { arg ->

        if(arg == Unit) {
            println()
        }

        print(arg)
        out
    }

    private fun Scope.define(name: String, value: Any) =
        this.declare(name, Variable(false, typeOf(value), value))

    private fun define(name: String, value: Any) =
        scope.declare(name, Variable(false, typeOf(value), value))

    init {

        val pass = func { }

        //

        CakeList.Type = object : CakeTypeObject(emptyList(), this.scope) {

            override val label: String = "List"

            @Suppress("UNCHECKED_CAST")
            override fun coerce(v: Any): Any? = when (v) {
                is CakeList -> v
                is Collection<*> -> CakeList(v.toList() as List<Any>)
                else -> null
            }

            override fun run(arg: Any) = EMPTY

        }

        val types = mapOf(
            IntType to "Int",
            DoubleType to "Double",
            StringType to "String",
            BoolType to "Bool",
            FunctionType to "Function",
            CakeList.Type to "List",
            UnitType to "Unit",
            FailType to "Fail"
        )
        for ((t, n) in types) define(n, t)

        scope.declare("unit", Variable(false, UnitType, Unit))

        scope.declare("fail", Variable(false, UnitType, Fail))

        define("out", out)

        define("outln", func { arg ->
            if(arg == Unit) println() else println(arg)
        })

        define("if", func { whenTrue ->

            func { arg1 ->

                if(arg1 is Boolean) {

                    if(arg1)
                        (whenTrue as CakeFunction).run(null)

                    else
                        Fail

                } else func { cond ->

                    if(cond == true)
                        (whenTrue as CakeFunction).run(null)
                    else
                        (arg1 as CakeFunction).run(null)

                }
            }

        })

        define("is", func { arg0 ->
            func { arg1 ->
                (arg1 as CakeType).coerce(arg0) != null
            }
        })

        fun Any.asIterator() = when(this) {

            is Sequence<*> -> iterator()

            is Iterable<*> -> iterator()

            is Iterator<*> -> this

            is BaseStream<*, *> -> iterator()

            else -> null

        }

        fun Any._asSequence() = when(this) {

            is Sequence<*> -> this

            is Iterable<*> -> Sequence { this.iterator() }

            is Iterator<*> -> Sequence { this }

            is BaseStream<*, *> -> Sequence { this.iterator() }

            else -> null

        }

        define("for", func { f ->

            func { itr ->

                (itr.asIterator())?.forEach { i ->

                    (f as CakeFunction).run(i)

                } ?: throw RuntimeException("$itr is not iterable!")

            }
        })

        define("loop", func { f ->

            while((f as CakeFunction).run(null) == true);

        })

        define("in", func { readln() })

        define("tryInt", func {
            if(it is Number) it.toInt() else if(it is String) it.toIntOrNull() ?: Fail else Fail
        })

        define("tryDouble", func {
            if(it is Number) it.toDouble() else if(it is String) it.toDoubleOrNull() ?: Fail else Fail
        })

        define("str", func {
            it.toString()
        })

        define("list", CakeList(emptyList()))

        define("dict", func { arg0 ->
            when (arg0) {
                Unit -> emptyMap<Any, Any>()
                is Map<*, *> -> func { arg1 ->
                    arg0 + arg1 as Map<*, *>
                }
                else -> func { arg1 ->
                    mapOf(arg0 to arg1)
                }
            }
        })

        define("irange", func { from ->
            func { to ->
                ((from as Int)..(to as Int)) as IntProgression
            }
        })

        define("get", func { list ->
            func { index -> when(list) {
                is CakeList -> list.get(index as Int)
                is Map<*, *> -> list[index]
            }
        }})

        fun merge(itr: Iterator<*>): Any {

            var node: INode = NodeConst(itr.next()!!)
            while(itr.hasNext()) {

                node = NodePlus(node, NodeConst(itr.next()!!))

            }

            return node.evalAt(this) //never use runtime :)

        }

        define("merge", func { list -> when(list) {

            is Iterable<*> -> merge(list.iterator())

            is Sequence<*> -> merge(list.iterator())

            else -> throw RuntimeException()

        } })

        define("seq", func { list ->
            (list as CakeList).list.asSequence()
        })

        define("map", func { mapper ->
            func { list ->

                when(list) {
                    is CakeList -> CakeList((list).list.asSequence().map { (mapper as CakeFunction).run(it) }.toList())
                    else -> list._asSequence()?.map { (mapper as CakeFunction).run(it) } ?: throw RuntimeException()
                }

            }
        })

        define("mapIndexed", func { mapper ->
            func { list ->

                when(list) {
                    is CakeList -> CakeList((list).list.asSequence().mapIndexed { i, v -> mapper.runF(i).runF(v) }.toList())
                    else -> list._asSequence()?.map { (mapper as CakeFunction).run(it) } ?: throw RuntimeException()
                }

            }
        })

        define("filter", func { fil ->
            func { list ->

                when(list) {
                    is CakeList -> CakeList((list).list.asSequence().filter { (fil as CakeFunction).run(it) as Boolean }.toList())
                    else -> list._asSequence()?.filter { (fil as CakeFunction).run(it) as Boolean } ?: throw RuntimeException()
                }

            }
        })

        define("indexOf", func { list ->
            func { element ->
                (list as CakeList).list.indexOf(element)
            }
        })

        define("collect", func { list ->

            @Suppress("UNCHECKED_CAST")
            when(list) {
                is Sequence<*> -> CakeList(list.toList() as List<Any>)
                is Iterable<*> -> CakeList(list.toList() as List<Any>)
                is Stream<*> -> CakeList(list.toList())
                else -> list._asSequence()?.toList() ?: throw RuntimeException()
            }

        })

        define("produce", func { block ->
            val block = block as? CakeFunction ?: throw IllegalArgumentException("The argument must be CakeFunction")

            val l = mutableListOf<Any>()

            while (true) {

                val r = block.run(l.size)

                if(r === Unit)
                    break

                l += r

            }

            return@func CakeList(l)

        })

        define("produceWithSize", func { block ->

            val block = block as? CakeFunction ?: throw IllegalArgumentException("The argument must be CakeFunction")

            func { size ->

                val size = size as? Int ?: throw IllegalArgumentException("The argument must be Int")

                CakeList(List(size) { block.run(it) })

            }
        })

        define("mean", func { list -> when(list) {
            is Iterable<*> -> list.map { (it as Number).toDouble() }.average()
            is Sequence<*> -> list.map { (it as Number).toDouble() }.average()
            else -> throw RuntimeException()
        }})

        define("panic", func { msg ->
            throw RuntimeException("CAKE RUNTIME PANIC! msg: ${(msg as? CakeFunction)?.run(null)}")
        })

        define("randInt", func { arg ->
            when(arg) {
                Unit -> Random.nextInt()
                is IntProgression -> Random.nextInt(arg.first, arg.last+1)
                is Int -> Random.nextInt(arg)
                else -> throw RuntimeException()
            }
        })

        define("randDouble", func { arg ->
            when(arg) {
                Unit -> Random.nextDouble()
                is Double -> Random.nextDouble(arg)
                else -> throw RuntimeException()
            }
        })

        //String

        define("split", func { arg0 ->
            val delimiter = arg0 as String
            func { arg1 ->
                CakeList((arg1 as CharSequence).split(delimiter))
            }
        })

        //List

        CakeList.Type.namespace(this).scope.run {

            define("size", func { self ->
                (self as CakeList).size()
            })

            define("take", func { self ->
                func { n ->
                    (self as CakeList).take(n as Int)
                }
            })

            define("drop", func { self ->
                func { n ->
                    (self as CakeList).drop(n as Int)
                }
            })

            define("append", func { self ->
                func { x ->
                    (self as CakeList).append(x)
                }
            })

            define("concat", func { self ->
                func { other ->
                    (self as CakeList).concat(other as CakeList)
                }
            })

        }

        if (withPrelude) loadPrelude()

    }

    fun execBytecode(bytes: ByteArray): Any = CakeBytecode.decode(bytes).evalAt(this)

    fun exec(input: InputStream, name: String): Any = CakeParser(input, name).parse().evalAt(this)

    fun runFile(file: File): Any {
        val key = file.canonicalPath
        loaded.add(key)
        val saved = baseDir
        baseDir = file.absoluteFile.parentFile ?: File(".")
        try {

            return when(file.extension) {
                "cake" -> file.inputStream().use { exec(it, file.path) }
                "ckb" -> execBytecode(file.readBytes())
                else -> throw RuntimeException()
            }

        } catch (e: Throwable) {
            loaded.remove(key) // 失敗したら未読み込みに戻す
            throw e
        } finally {
            baseDir = saved
        }
    }

    private fun nativeCakeFilePathName(path: String) = "<PRELUDE $path>"

    fun useFile(path: String) {

        if(isLoadingPrelude) {

            val path = if (path.endsWith(".cake")) path else "$path.cake"

            val name = nativeCakeFilePathName(path)

            if(name in path)
                return

            loaded.add(nativeCakeFilePathName(path))
            (CakeRuntime::class.java.getResourceAsStream("/$path") ?: throw RuntimeException("$path.cake がクラスパスに見つかりません）")).use { exec(it, path) }
            return

        }

        val file = resolve(path)
        if (file.canonicalPath in loaded) return // 読み込み済み（循環 use もここで止まる）
        runFile(file)

    }

    /**
     * accept .cake or .ckb
     */
    private fun resolve(path: String): File {

        val name = if (path.endsWith(".cake")) path else "$path.cake"
        val f = File(name)
        var file = if (f.isAbsolute) f else File(baseDir, name)
        if (!file.isFile) {

            val name = if (path.endsWith(".ckb")) path else "$path.ckb"
            val f = File(name)
            file = if (f.isAbsolute) f else File(baseDir, name)

            if (!file.isFile) throw RuntimeException("use: ファイルが見つかりません: $path（探した場所: ${file.path}）")
        }
        return file
    }

    private fun loadPrelude() {

        try {
            isLoadingPrelude = true

            val stream = CakeRuntime::class.java.getResourceAsStream("/prelude.cake")
                ?: throw RuntimeException("prelude.cake がクラスパスに見つかりません（src/main/resources に置く）")
            stream.use { exec(it, "prelude.cake") }

        } finally {
            isLoadingPrelude = false
        }


    }

}