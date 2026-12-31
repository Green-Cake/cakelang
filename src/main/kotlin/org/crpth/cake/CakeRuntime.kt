package org.crpth.cake

import org.crpth.cake.CakeSeq.Companion.EMPTY
import org.crpth.cake.func.CakeFunction
import org.crpth.cake.func.run
import org.crpth.cake.func.tailFunc
import org.crpth.cake.node.INode
import org.crpth.cake.node.NodeConst
import org.crpth.cake.node.NodePlus
import org.crpth.cake.node.evalAt
import org.crpth.cake.type.BuiltinMaybe
import org.crpth.cake.type.BuiltinResult
import org.crpth.cake.type.Boxes
import org.crpth.cake.type.CakeType
import org.crpth.cake.type.CakeTypeObject
import org.crpth.cake.type.JavaSimpleType
import org.crpth.cake.type.boxed
import java.io.File
import java.io.InputStream
import java.util.stream.BaseStream
import java.util.stream.Stream
import kotlin.random.Random

class CakeRuntime(
    var baseDir: File = File("."),   // 相対パスの use の基準
    withPrelude: Boolean = true,
    /** すでに動いているランタイムと並べて使う（CakeSession）。Seq と Maybe は、作り直さずに同じものを使う */
    internal val guest: Boolean = false,
) {

    companion object {

        /** 自分のプログラムで、同じ名前を宣言し直してもよい組み込みの名前 */
        val WEAK_NAMES = setOf("Result", "try", "Type")

        val AnyType = wrapClass<Any>()
        val IntType = wrapClass<Int>()
        val DoubleType = wrapClass<Double>()
        val StringType = wrapClass<String>()
        val BoolType = wrapClass<Boolean>()
        val LongType = JavaSimpleType(Long::class.javaObjectType)
        val FloatType = JavaSimpleType(Float::class.javaObjectType)
        val ShortType = JavaSimpleType(Short::class.javaObjectType)
        val ByteType = JavaSimpleType(Byte::class.javaObjectType)
        val CharType = JavaSimpleType(Char::class.javaObjectType)
        val FunctionType = wrapClass<CakeFunction>()
        val UnitType = wrapClass<Unit>()
        /** 型の値の型（@Type<T!>）*/
        val TypeType = wrapClass<CakeType>()
        val NothingType = JavaSimpleType(Nothing::class.java)

        /** var の型: enum のバリアントの値なら、その enum（ほかのバリアントも代入できる）*/
        fun varTypeOf(v: Any): CakeType = (v as? CakeObject)?.type?.enumOf ?:
            // 関数のクラスは 1 つずつ違うので、var にはどの関数でも代入できるようにする
            if (v is CakeFunction && v !is CakeObject && v !is ISeq && v !is CakeType) FunctionType else typeOf(v)

        fun typeOf(v: Any): CakeType = when (v) {
            is CakeObject -> v.type
            is ISeq -> CakeSeq.Type
            else -> JavaSimpleType(v::class.java)
        }

        fun memberTypeOf(v: Any): CakeType = when (v) {
            is CakeObject -> v.type
            is ISeq -> CakeSeq.Type
            is CakeFunction -> wrapperOf(CakeFunction::class.java)
            else -> wrapperOf(v.javaClass)
        }

        fun wrapperOf(clazz: Class<*>): JavaSimpleType = JavaSimpleType(clazz.boxed())

    }

    object NodePositions {
        private val map: MutableMap<INode, SourcePos> =
            java.util.Collections.synchronizedMap(java.util.WeakHashMap())

        operator fun get(node: INode): SourcePos? = map[node]
        operator fun set(node: INode, pos: SourcePos?) {
            if (pos == null) map.remove(node) else map[node] = pos
        }
    }

    /** コンパイル済みコードの、1回だけ実行される領域の let の表 */
    @JvmField var cakeGlobals: Array<Any?> = arrayOfNulls(0)

    /** trait Box を実装した型: 定義したノードのフィールドの並び → 型（コンパイル版が、値を包むときに引く）*/
    val boxTypes: MutableMap<Any, CakeType> = java.util.Collections.synchronizedMap(java.util.IdentityHashMap())

    var isLoadingPrelude = false
        private set

    val rootScope = Scope()   // グローバルスコープ。Class ごとの namespace の親

    // 今のスコープはスレッドごとに持つ（Java のスレッドから Cake の関数が呼ばれても、混ざらないように）
    private val mainThread = Thread.currentThread()
    private var mainScope = rootScope
    private val otherScope = ThreadLocal<Scope>()
    var scope: Scope
        get() = if (Thread.currentThread() === mainThread) mainScope else otherScope.get() ?: rootScope
        set(s) { if (Thread.currentThread() === mainThread) mainScope = s else otherScope.set(s) }

    /** out と outln の書き先。null なら標準出力 */
    var output: ((String) -> Unit)? = null

    /** 関数の呼び出しを見張るもの（ブラウザーで試すページで、深い再帰と終わらない計算を止めるため）。普段は null */
    var watch: CallWatch? = null

    /** false なら警告を出さない（型検査で出したあとなど）*/
    var warnings = true
    private val warned = HashSet<String>()

    /** 警告を1度だけ出す */
    fun warn(message: String, pos: SourcePos?) {
        val s = if (pos != null) "警告: $pos: $message" else "警告: $message"
        if (!warnings || !synchronized(warned) { warned.add(s) }) return
        output?.invoke(s + "\n") ?: System.err.println(s)
    }

    private fun write(s: String) { output?.invoke(s) ?: print(s) }
    private fun writeLine(s: String) { output?.invoke(s + "\n") ?: println(s) }

    private val classNamespaces = HashMap<Class<*>, CakeNamespace>()

    /** 配列と a..b の範囲では、Seq の関数が使える（arr$map など）*/
    fun classNamespace(clazz: Class<*>): CakeNamespace =
        if (isSeqLike(clazz)) CakeSeq.Type.namespace(this)
        else classNamespaces.getOrPut(clazz.boxed()) {
            CakeNamespace({ clazz.boxed().simpleName }, rootScope, self = wrapperOf(clazz))
        }

    /** guest のときの、Seq の namespace */
    internal val seqNamespace by lazy {
        // 元のランタイムの分は、別のスレッドで動き出す前に、ここで初期化しておく
        val shared = CakeSeq.Type.sharedNamespace.also { it.initialize(this) }
        CakeNamespace({ "Seq" }, rootScope, self = CakeSeq.Type).also { it.parentNs = shared }
    }

    private val loaded = HashSet<String>()
    /** 同梱のライブラリを読み込んだスコープ */
    private val libraryScopes = HashMap<String, Scope>()

    val out: CakeFunction = func { arg ->

        if(arg == Unit) {
            writeLine("")
        }

        write(arg.toString())
        out
    }

    private fun Scope.define(name: String, value: Any) =
        this.declare(name, Variable(false, typeOf(value), value))

    private fun define(name: String, value: Any) =
        scope.declare(name, Variable(false, typeOf(value), value))

    init {

        //

        if (!guest) CakeSeq.Type = org.crpth.cake.type.SeqTrait(this, this.scope) else seqNamespace

        val types = mapOf(
            AnyType to "_",
            IntType to "Int",
            DoubleType to "Double",
            StringType to "String",
            BoolType to "Bool",
            LongType to "Long",
            FloatType to "Float",
            ShortType to "Short",
            ByteType to "Byte",
            CharType to "Char",
            FunctionType to "Function",
            CakeSeq.Type to "Seq",
            UnitType to "Unit",
            TypeType to "Type",
        )

        for ((t, n) in types) define(n, t)

        scope.declare("unit", Variable(false, UnitType, Unit))

        define("out", out)

        define("outln", func { arg ->
            writeLine(if (arg == Unit) "" else arg.toString())
        })

        define("if", func { whenTrue ->
            val thenFn = whenTrue as CakeFunction
            tailFunc { arg1 ->
                if (arg1 is Boolean) {
                    if (arg1) BuiltinMaybe.boxResult(thenFn.runTail()) else BuiltinMaybe.nullValue
                } else {
                    val elseFn = arg1 as CakeFunction
                    tailFunc { cond -> if (cond == true) thenFn.runTail() else elseFn.runTail() }
                }
            }
        })

        fun Any.bool(): Boolean = when(this) {
            is Boolean -> this
            is CakeFunction -> this.run() as Boolean
            else -> throw RuntimeException()
        }

        define("is", func { arg0 ->
            func { arg1 ->
                when (arg1) { // 数の型は、広げずに調べる（(1, Double) ~ is は false）
                    is JavaSimpleType -> arg1.isInstance(arg0)
                    is org.crpth.cake.type.WrapperTypeObject -> arg1.simpleType.isInstance(arg0)
                    else -> (arg1 as CakeType).coerce(arg0) != null
                }
            }
        })

        define("typeOf", func { arg0 ->
            typeOf(arg0)
        })

        define("and", func { a ->
            func { b ->
                a.bool() && b.bool()
            }
        })

        define("or", func { a ->
            func { b ->
                a.bool() || b.bool()
            }
        })

        fun Any._asSequence() = elementsOf(this)
        val runtime = this
        /** 関数の最後の式（失敗した Result を捨てたときの警告の位置）*/
        fun lastOf(f: Any) = (f as? org.crpth.cake.func.CakeClosure)?.last

        define("for", func { f ->

            func { itr ->

                (itr._asSequence())?.forEach { i ->

                    Boxes.dropped((f as CakeFunction).run(i), runtime, lastOf(f))

                } ?: throw RuntimeException("$itr is not iterable!")

            }
        })

        // n ~ repeat { i | … }: i を 0 から n - 1 まで変えて n 回くり返す
        define("repeat", func { f ->
            func { n ->
                val times = n as? Int ?: throw RuntimeException("repeat の回数は Int である必要があります: $n")
                for (i in 0 until times) Boxes.dropped((f as CakeFunction).run(i), runtime, lastOf(f))
            }
        })

        define("loop", func { f ->

            while(BuiltinMaybe.unwrap((f as CakeFunction).run(null)) == true);

        })

        define("in", func { if (output != null) throw RuntimeException("ここでは in（キーボードからの入力）は使えません") else readln() })

        // ブロックの値か、中で起きた例外を Result に包む
        define("try", func { block -> BuiltinResult.attempt { (block as? CakeFunction ?: throw RuntimeException("try には関数（{ … }）を渡してください")).run(Unit) } })

        // 数として読めれば Maybe.Value、読めなければ Maybe.Null
        define("tryInt", func {
            BuiltinMaybe.of(if(it is Number) it.toInt() else if(it is String) it.toIntOrNull() else null)
        })

        define("tryDouble", func {
            BuiltinMaybe.of(if(it is Number) it.toDouble() else if(it is String) it.toDoubleOrNull() else null)
        })

        // 数と Char の変換（小数は切り捨て）
        for ((name, type) in listOf("toInt" to IntType, "toLong" to LongType, "toFloat" to FloatType,
            "toDouble" to DoubleType, "toShort" to ShortType, "toByte" to ByteType, "toChar" to CharType)) {
            val c = type.clazz.boxed()
            define(name, func { org.crpth.cake.node.convertNumber(it, c, name) })
        }
        define("round", func { org.crpth.cake.node.roundToInt(it) }) // 四捨五入して Int に

        define("Builder", org.crpth.cake.type.WrapperTypeObject(CakeBuilder::class.java, listOf(AnyType)))

        define("str", func {
            it.toString()
        })

        define("seq", EMPTY)

        define("cache", func { f ->
            CachedFunction(f as CakeFunction)
        })

        define("irange", func { from ->
            func { to ->
                ((from as Int)..(to as Int)) as IntProgression
            }
        })

        define("get", func { index ->
            func { list -> when(list) {
                is ISeq -> list.at(index as Int)
                is Map<*, *> -> list[index]!!
                is List<*> -> list[index as Int] ?: Unit
                else -> if (list.javaClass.isArray) java.lang.reflect.Array.get(list, index as Int) ?: Unit else BuiltinMaybe.nullValue
            }
        }})

        fun merge(itr: Iterator<*>): Any {

            var node: INode = NodeConst(itr.next()!!)
            while(itr.hasNext()) {

                node = NodePlus(node, NodeConst(itr.next()!!))

            }

            return node.evalAt(this) //never use runtime :)

        }

        define("merge", func { list -> merge((elementsOf(list) ?: throw RuntimeException("${typeOf(list)}はmergeできません")).iterator()) })

        // xs ~ map { … } など: 繰り返せるものなら何でも受け取り、遅延した Seq を返す
        fun iter(v: Any, what: String): ISeq = seqOf(v) ?: elementsOf(v)?.let { SourceSeq(it) } ?: throw RuntimeException("${typeOf(v)}は${what}できません")

        define("map", func { mapper -> func { list -> MapSeq(iter(list, "map"), mapper as CakeFunction) } })

        define("mapIndexed", func { mapper -> func { list -> MapIndexedSeq(iter(list, "mapIndexed"), mapper as CakeFunction) } })

        define("filter", func { fil -> func { list -> FilterSeq(iter(list, "filter"), fil as CakeFunction) } })

        define("indexOf", func { element -> func { list -> iter(list, "indexOf").indexOfFirst { org.crpth.cake.node.cakeEquals(it, element) } } })

        define("collect", func { list ->
            if (list is CakeSeq) list
            else CakeSeq((list as? ISeq)?.items() ?: elementList(list) ?: throw RuntimeException("${typeOf(list)}はcollectできません"))
        })

        define("produce", func { block ->
            val block = block as? CakeFunction ?: throw IllegalArgumentException("The argument must be CakeFunction")

            val l = mutableListOf<Any>()

            while (true) {

                // unit か Maybe.Null で終わり。Maybe.Value なら中身を並べる
                val r = block.run(l.size)

                if(r === Unit || r === BuiltinMaybe.nullValue)
                    break

                l += BuiltinMaybe.unwrap(r)

            }

            return@func CakeSeq(l)

        })

        define("produceWithSize", func { block ->

            val block = block as? CakeFunction ?: throw IllegalArgumentException("The argument must be CakeFunction")

            func { size ->

                val size = size as? Int ?: throw IllegalArgumentException("The argument must be Int")

                CakeSeq(List(size) { block.run(it) })

            }
        })

        Runtime.getRuntime().gc()

        define("mean", func { list ->
            (elementsOf(list) ?: throw RuntimeException("${typeOf(list)}のmeanは計算できません")).map { (it as Number).toDouble() }.average()
        })

        define("panic", func { msg ->
            throw RuntimeException("CAKE RUNTIME PANIC! msg: ${if (msg is CakeFunction) msg.run(null) else msg}")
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
            func f1@{ arg1 ->

                return@f1 CakeSeq((arg1 as CharSequence).split(arg0 as String))

            }
        })

        //list

        define("iterator", func { block ->
            object : Iterator<Any> {

                private var last: Any? = null

                override fun next(): Any {
                    val n = (block as CakeFunction).run(last ?: Unit)
                    last = n
                    return n
                }

                override fun hasNext() = last != Unit

            }
        })

        define("size", func { self ->
            (self as? ISeq)?.length() ?: elementsOf(self)?.count() ?: throw RuntimeException("${typeOf(self)}の大きさは分かりません")
        })

        define("take", func { x -> func { self -> SeqOps.take(x, self) } })

        define("takeLast", func { x -> func { self -> SeqOps.takeLast(x, self) } })

        define("drop", func { x -> func { self -> SeqOps.drop(x, self) } })

        define("dropLast", func { x -> func { self -> SeqOps.dropLast(x, self) } })

        define("append", func { x -> func { self -> SeqOps.append(x, self) } })

        define("concat", func { other ->
            func { self ->

                when(self) {
                    is ISeq -> SeqOps.concat(other, self)
                    is String -> self.plus(other)
                    else -> throw NotImplementedError("")
                }

            }
        })

        NativeLibrary.install(this, !guest) // Seq / String の namespace の、Kotlin で書いたメンバー
        if (guest) scope.declare(BuiltinMaybe.NAME, BuiltinMaybe.variable()) else BuiltinMaybe.install(this) // 組み込みの enum Maybe
        if (guest) scope.declare(BuiltinResult.NAME, BuiltinResult.variable()) else BuiltinResult.install(this)
        scope.weak = WEAK_NAMES.toMutableSet()
        if (guest) markLibraryLoaded(nativeCakeFilePathName("list.cake")) // namespace Seq { … } は、元のランタイムが読み込んである

        if (withPrelude) loadPrelude()

    }

    fun exec(input: InputStream, name: String): Any = CakeParser(input, name, UseReader.files(if (isLoadingPrelude) null else baseDir)).parse().evalAt(this)

    fun runFile(file: File): Any {
        val key = file.canonicalPath
        loaded.add(key)
        val saved = baseDir
        baseDir = file.absoluteFile.parentFile ?: File(".")
        try {

            return when(file.extension) {
                "cake" -> file.inputStream().use { exec(it, file.path) }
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

    /**
     * use path
     *   prelude の読み込み中 … 同梱のライブラリ（クラスパスの /path.cake）
     *   それ以外 … ファイル。なければ同梱のライブラリ（use `dataframe` など。namespace の遅延初期化の中からも使える）
     */
    fun useFile(path: String) {
        val file = if (isLoadingPrelude) null else resolveOrNull(path)
        if (file == null) {
            val name = if (path.endsWith(".cake")) path else "$path.cake"
            val key = nativeCakeFilePathName(name)
            val stream = CakeRuntime::class.java.getResourceAsStream("/$name")
            if (stream == null) {
                if (isLoadingPrelude) throw RuntimeException("$name がクラスパスに見つかりません")
                resolve(path) // ファイルが見つからないエラーにする
                return
            }
            if (!markLibraryLoaded(key)) { // 読み込み済み
                stream.close()
                // 見えない場所（IO の中など）で読み込んであれば、宣言した名前をここにも置く
                val from = libraryScopes[key]
                if (from != null && generateSequence(scope) { it.parent }.none { it === from })
                    for (n in BlockNames.exported(name.removeSuffix(".cake"), UseReader.files(null)))
                        if (scope.findLocal(n) == null) from.findLocal(n)?.let { scope.adopt(n, it) }
                return
            }
            libraryScopes[key] = scope
            try {
                stream.use { exec(it, name) }
            } catch (e: Throwable) {
                loaded.remove(key)
                throw e
            }
            return
        }
        if (file.canonicalPath in loaded) return // 読み込み済み（循環 use もここで止まる）
        runFile(file)
    }

    /** 同梱のライブラリ（key は "<PRELUDE name.cake>"）を読み込み済みにする。すでにそうなら false */
    fun markLibraryLoaded(key: String): Boolean = loaded.add(key)

    private fun resolveOrNull(path: String): File? = try { resolve(path) } catch (_: RuntimeException) { null }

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