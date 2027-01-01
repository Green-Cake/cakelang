package org.crpth.cake.compile

import org.crpth.cake.*
import org.crpth.cake.node.*
import org.crpth.cake.func.*
import org.crpth.cake.type.*
import org.crpth.cake.CakeRuntime.Companion.typeOf
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.lang.classfile.ClassFile
import java.lang.classfile.ClassHierarchyResolver
import java.lang.classfile.CodeBuilder
import java.lang.classfile.TypeKind
import java.lang.constant.ClassDesc
import java.lang.constant.ConstantDesc
import java.lang.constant.ConstantDescs
import java.lang.constant.ConstantDescs.CD_Boolean
import java.lang.constant.ConstantDescs.CD_Double
import java.lang.constant.ConstantDescs.CD_Integer
import java.lang.constant.ConstantDescs.CD_Object
import java.lang.constant.ConstantDescs.CD_String
import java.lang.constant.ConstantDescs.CD_boolean
import java.lang.constant.ConstantDescs.CD_double
import java.lang.constant.ConstantDescs.CD_int
import java.lang.constant.ConstantDescs.INIT_NAME
import java.lang.constant.ConstantDescs.MTD_void
import java.lang.constant.ConstantDescs.CD_void
import java.lang.constant.DirectMethodHandleDesc
import java.lang.constant.DynamicCallSiteDesc
import java.lang.constant.MethodHandleDesc
import java.lang.constant.MethodTypeDesc
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.IdentityHashMap
import java.util.Properties
import java.util.jar.Attributes
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import java.util.jar.Manifest

// ============================================================
// CakeCompiler — Cake の AST を JVM のクラスファイルにする（JDK 24 の ClassFile API）
//
//   val prog = CakeCompiler.compile(File("main.cake"))
//   prog.run()                        // メモリ上で読み込んで実行
//
//   val lib = CakeCompiler.compileJar(File("shop.cake"))
//   lib.writeJar(File("shop.jar"))    // 単体で動き（java -jar shop.jar）、Java からも使える jar（shop.Item、shop.Shop）
//   lib.writeClasses(File("out"))     // .class とソースの索引を書き出す
//
// 直接のバイトコードになるもの
//   定数、ブロック、関数リテラル、呼び出し、四則演算・比較（Int 同士は高速経路）、
//   変数、宣言・代入・return・.name・$name・*f・分解・&（子だけ計算してノードに渡す）、
//   use（コンパイル時に読み込み先も一緒にコンパイル）
//
// 組み込みの解決
//   プログラムのどこでも宣言されていない組み込みの名前は、ランタイムごとに1回だけ引いて使い回す。
//   cond ~ if { } { } / xs ~ for { x | } / loop { } は、ブロックがリテラルなら、
//   関数呼び出しではなく分岐とループとしてそのまま展開する。
//
// それ以外のノード（#( ) や # など）は、そのノードの解釈実行を呼ぶ。
// ============================================================

class CompiledProgram internal constructor(
    val prefix: String,
    val classes: Map<String, ByteArray>,
    val program: ProgramAst,
    private val runtimeNames: Set<String>,
) {
    /** メモリ上で読み込んで実行する */
    fun run(rt: CakeRuntime = CakeRuntime(File("."))): Any {
        val loader = MemoryClassLoader(classes, CakeRuntime::class.java.classLoader)
        Class.forName(prefix, true, loader) // 入口のクラスを読み込む（静的初期化で ProgramRegistry に登録される）
        val entry = ProgramRegistry.of(loader, prefix)
        val globals = CakeLinker.link(program, entry, runtimeNames)
        return CakeLinker.runMain(entry, rt, globals)
    }

    /** .class とソースの索引を dir に書き出す（java -cp dir:ランタイム <prefix> で実行） */
    fun writeClasses(dir: File) {
        for ((name, bytes) in classes) {
            val f = File(dir, name.replace('.', '/') + ".class")
            f.parentFile.mkdirs()
            f.writeBytes(bytes)
        }
        for ((name, bytes) in resources()) {
            val f = File(dir, name)
            f.parentFile.mkdirs()
            f.writeBytes(bytes)
        }
    }

    /** 生成クラス、ソース、Cake のランタイム、Kotlin の標準ライブラリをまとめた jar */
    fun writeJar(out: File) {
        val mf = Manifest()
        mf.mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
        mf.mainAttributes[Attributes.Name.MAIN_CLASS] = prefix // 生成した入口のクラス（main を持つ）

        JarOutputStream(FileOutputStream(out), mf).use { jar ->
            val seen = hashSetOf("META-INF/MANIFEST.MF")
            fun put(name: String, data: ByteArray) {
                if (!seen.add(name)) return
                jar.putNextEntry(JarEntry(name))
                jar.write(data)
                jar.closeEntry()
            }
            for ((name, bytes) in classes) put(name.replace('.', '/') + ".class", bytes)
            for ((name, bytes) in resources()) put(name, bytes)
            listOfNotNull(location(CakeRuntime::class.java), location(Unit::class.java))
                .distinct()
                .forEach { copyFrom(it, ::put) }
            // Gradle ではリソースがクラスと別の場所にあるので、prelude と同梱のライブラリ（.cake）は明示的に入れる
            CakeRuntime::class.java.getResource("/prelude.cake")?.let { url ->
                if (url.protocol == "file") {
                    File(url.toURI()).parentFile.listFiles { f -> f.isFile && f.extension == "cake" }?.forEach { put(it.name, it.readBytes()) }
                } else {
                    url.openStream().use { put("prelude.cake", it.readBytes()) }
                }
            }
        }
    }

    private fun resources(): List<Pair<String, ByteArray>> {
        val props = Properties()
        props.setProperty("prefix", prefix)
        props.setProperty("files", program.files.size.toString())
        program.files.forEachIndexed { i, f -> props.setProperty("file.$i.name", f.display) }
        for ((from, path, to) in program.uses) props.setProperty("use.$from.$path", to.toString())

        val buf = ByteArrayOutputStream()
        OutputStreamWriter(buf, Charsets.UTF_8).use { props.store(it, "Cake program") }

        val dir = ResourceSourceSet.dir(prefix)
        return listOf("$dir/program.properties" to buf.toByteArray()) +
            program.files.mapIndexed { i, f -> "$dir/$i.cake" to f.text.toByteArray(Charsets.UTF_8) }
    }

    private fun location(c: Class<*>): File? =
        c.protectionDomain?.codeSource?.location?.toURI()?.let(::File)

    private fun copyFrom(loc: File, put: (String, ByteArray) -> Unit) {
        if (loc.isDirectory) {
            loc.walkTopDown().filter { it.isFile }.forEach {
                val name = it.relativeTo(loc).invariantSeparatorsPath
                if (keep(name)) put(name, it.readBytes())
            }
        } else if (loc.isFile) {
            JarFile(loc).use { jf ->
                for (e in jf.entries()) {
                    if (!e.isDirectory && keep(e.name)) put(e.name, jf.getInputStream(e).use { it.readBytes() })
                }
            }
        }
    }

    // 署名ファイルと module-info は入れない（ほかの jar の署名が合わなくなるため）
    private fun keep(name: String): Boolean {
        val u = name.uppercase()
        if (u == "META-INF/MANIFEST.MF") return false
        if (u.startsWith("META-INF/") && (u.endsWith(".SF") || u.endsWith(".RSA") || u.endsWith(".DSA") || u.endsWith(".EC"))) return false
        return !name.endsWith("module-info.class")
    }
}

class MemoryClassLoader(private val classes: Map<String, ByteArray>, parent: ClassLoader) : ClassLoader(parent) {
    override fun findClass(name: String): Class<*> {
        val b = classes[name] ?: throw ClassNotFoundException(name)
        return defineClass(name, b, 0, b.size)
    }
}

object CakeCompiler {

    fun compile(main: File, prefix: String = "CakeProgram"): CompiledProgram =
        compile(FileSourceSet(main), prefix)

    /** jar に書き出す形: Java から普通のクラスとして使える。関数と変数は、ファイル名のクラス（shop.cake → shop.Shop）に入る */
    fun compileJar(main: File, pkg: String? = null): CompiledProgram {
        val name = pkg ?: JavaExport.packageName(main.nameWithoutExtension)
        JavaExport.checkPackage(name)
        return compile(FileSourceSet(main), name + "." + JavaExport.className(main.nameWithoutExtension), name)
    }

    /** pkg … jar に書き出すときの、Java のパッケージ */
    fun compile(src: CakeSourceSet, prefix0: String = "CakeProgram", pkg: String? = null): CompiledProgram {
        val p = CakeLinker.collect(src)
        // ファイル名と同じ名前の型（shop.cake の Shop）があれば、関数のクラスの名前をずらす
        val prefix = if (pkg != null && p.files.any { f -> f.ast.children.any { it is NodeVarDecl && it.name.equals(prefix0.substringAfterLast('.'), ignoreCase = true) } }) prefix0 + "Module" else prefix0
        val probe = CakeRuntime(File(".")) // 組み込みの名前と、実行時の namespace を調べるため
        val runtimeNames = probe.scope.localNames().toSet()
        val checker = CakeTypeChecker(runtimeNames, probe)
        checker.check(p) // 型エラーがあればここで止まる
        val builtins = runtimeNames - p.declared
        val export = pkg?.let { JavaExport(checker, p, it, prefix) }
        export?.let { p.javaNames = it.names }
        val hidden = if (export != null) ClassFile.ACC_SYNTHETIC else 0
        // 生成するクラスの階層（スタックマップの計算に使う）: レコードのクラスと enum の sealed interface
        val shapes = RecordShapes(checker, p, prefix)
        val generated = HashMap<ClassDesc, ClassHierarchyResolver.ClassHierarchyInfo>()
        val CD_REC = ClassDesc.of(CakeRecord::class.java.name)
        for ((i, n) in p.nodes.withIndex()) when (n) {
            is NodeRecordType -> generated[ClassDesc.of(CakeLinker.recordClassName(prefix, i, p))] =
                ClassHierarchyResolver.ClassHierarchyInfo.ofClass(shapes.of(n).let { s -> s.parentClass ?: s.javaParent?.let { ClassDesc.of(it.name) } } ?: CD_REC)
            is NodeEnum -> generated[ClassDesc.of(enumIfaceName(prefix, i, p))] = ClassHierarchyResolver.ClassHierarchyInfo.ofInterface()
        }
        val cf = ClassFile.of(
            ClassFile.ClassHierarchyResolverOption.of(
                ClassHierarchyResolver { generated[it] }
                    .orElse(ClassHierarchyResolver.defaultResolver())
                    .orElse(ClassHierarchyResolver.ofResourceParsing(CakeRuntime::class.java.classLoader)) // クラスファイルを読んで調べる（読み込まない）
            )
        )
        val out = LinkedHashMap<String, ByteArray>()
        out[prefix] = ByteArray(0) // 入口のクラスは最後に作る（生成したクラスの一覧が要るので）。順番だけ先頭に
        val unitIndices = ArrayList<Int>() // $U<i> のうち CompiledUnit のもの

        val res = CakeResolver(builtins).resolve(p)
        val types = TypeInfo(checker, res, shapes)
        findDirects(checker, res, types, builtins)

        /** 領域（ファイル、namespace / 型の本体、スコープ方式の関数）: CompiledUnit.eval(CakeRuntime) */
        fun regionUnit(name: String, body: INode, fs: FnScope, fn: NodeFunction? = null) {
            if (name.startsWith("$prefix\$U")) unitIndices += name.removePrefix("$prefix\$U").toInt()
            out[name] = cf.build(ClassDesc.of(name)) { cb ->
                cb.withVersion(ClassFile.JAVA_17_VERSION, 0)
                cb.withFlags(ClassFile.ACC_PUBLIC or ClassFile.ACC_FINAL or ClassFile.ACC_SUPER)
                cb.withInterfaceSymbols(CD_UNIT)
                cb.withMethodBody(INIT_NAME, MTD_void, ClassFile.ACC_PUBLIC) { c ->
                    c.aload(0)
                    c.invokespecial(CD_Object, INIT_NAME, MTD_void)
                    c.return_()
                }
                cb.withMethodBody("eval", MethodTypeDesc.of(CD_Object, CD_RUNTIME), ClassFile.ACC_PUBLIC) { c ->
                    Gen(c, p, res, types, prefix, builtins, MethodCtx(fs, fs.jvm)).regionBody(body, fn)
                }
            }
        }

        /** JVM の変数を使う関数: FastFn を継承したクラス */
        fun fastFn(name: String, fn: NodeFunction, fs: FnScope) {
            out[name] = cf.build(ClassDesc.of(name)) { cb ->
                cb.withVersion(ClassFile.JAVA_17_VERSION, 0)
                cb.withFlags(ClassFile.ACC_PUBLIC or ClassFile.ACC_FINAL or ClassFile.ACC_SUPER)
                cb.withSuperclass(CD_FASTFN)
                cb.withMethodBody(INIT_NAME, MT_FAST_INIT, ClassFile.ACC_PUBLIC) { c ->
                    c.aload(0)
                    c.aload(1); c.aload(2); c.aload(3); c.aload(4); c.aload(5)
                    c.invokespecial(CD_FASTFN, INIT_NAME, MT_FAST_INIT)
                    c.return_()
                }
                cb.withMethodBody("body", MT_FAST_BODY, ClassFile.ACC_PUBLIC) { c ->
                    Gen(c, p, res, types, prefix, builtins, MethodCtx(fs, true)).fastBody(fn)
                }
                // let で定義した関数: 引数をまとめて受け取る static メソッド d（引数が揃った呼び出し用）
                types.directs[fn]?.let { info ->
                    val inner = res.fnOf[info.chain.last()]!!
                    cb.withMethodBody("d", info.desc(ClassDesc.of(name)), ClassFile.ACC_PUBLIC or ClassFile.ACC_STATIC) { c ->
                        Gen(c, p, res, types, prefix, builtins, MethodCtx(inner, true)).directBody(info)
                    }
                }
            }
        }

        for ((i, n) in p.nodes.withIndex()) {
            when (n) {
                is NodeFunction -> res.fnOf[n]?.let { fs ->
                    if (fs.fast) fastFn(CakeLinker.unitName(prefix, i), n, fs)
                    else regionUnit(CakeLinker.unitName(prefix, i), n.block, fs, n)
                }
                is NodeNamespace -> res.regionOf[n.body]?.let { regionUnit(CakeLinker.unitName(prefix, i), n.body, it) }
                is NodeTrait -> {
                    res.regionOf[n.body]?.let { regionUnit(CakeLinker.unitName(prefix, i), n.body, it) }
                    // trait は JVM の interface にする（メソッドは cake$名前(self より前の引数…)）
                    checker.traitDefs[n]?.let { td ->
                        val name = traitIfaceName(prefix, i, p)
                        out[name] = cf.build(ClassDesc.of(name)) { cb ->
                            cb.withVersion(ClassFile.JAVA_17_VERSION, 0)
                            cb.withFlags(ClassFile.ACC_PUBLIC or ClassFile.ACC_INTERFACE or ClassFile.ACC_ABSTRACT)
                            for ((m, k) in td.dispatchMembers()) {
                                cb.withMethod(traitMethodName(m), MethodTypeDesc.of(CD_Object, *List(k - 1) { CD_Object }.toTypedArray()),
                                    ClassFile.ACC_PUBLIC or ClassFile.ACC_ABSTRACT or hidden) { }
                            }
                            export?.traitMembers(cb, i, td)
                        }
                    }
                }
                is NodeEnum -> {
                    // enum は JVM の sealed interface にする（許すサブクラスは、バリアントのレコードのクラス）
                    val name = enumIfaceName(prefix, i, p)
                    out[name] = cf.build(ClassDesc.of(name)) { cb ->
                        cb.withVersion(ClassFile.JAVA_17_VERSION, 0)
                        cb.withFlags(ClassFile.ACC_PUBLIC or ClassFile.ACC_INTERFACE or ClassFile.ACC_ABSTRACT)
                        // enum の本体で実装した trait と Java の interface
                        checker.enumDefs[n]?.base?.let { b ->
                            val supers = b.traits.mapNotNull { td -> td.node?.let { p.index[it] }?.let { ClassDesc.of(traitIfaceName(prefix, it, p)) } } +
                                b.javaIfaces.map { ClassDesc.ofDescriptor(it.descriptorString()) }
                            if (supers.isNotEmpty()) cb.withInterfaceSymbols(supers.distinct())
                        }
                        cb.with(java.lang.classfile.attribute.PermittedSubclassesAttribute.ofSymbols(
                            n.variants.map { (_, v) -> ClassDesc.of(CakeLinker.recordClassName(prefix, p.index[v]!!, p)) }))
                        export?.enumMembers(cb, i, n)
                    }
                }
                is NodeRecordType -> {
                    // レコードの Java のクラス（コンパイル時に作るので、jar の実行に ClassFile API は不要）
                    val rc = CakeLinker.recordClassName(prefix, i, p)
                    // 実装した trait は JVM の interface として実装する
                    val rdef = checker.recordDefs[n]
                    // enum のバリアントは、その enum の sealed interface を実装する
                    val enumIface = rdef?.enumOf?.node?.let { p.index[it] }?.let {
                        RecordClassGen.TraitIface(ClassDesc.of(enumIfaceName(prefix, it, p)), emptyList())
                    }
                    // 親が実装した trait のうち、この型が上書きしたメンバーは、もう一度作る
                    val redone = rdef?.parent?.ancestors()?.flatMap { it.traits }.orEmpty().toList().map { td -> td to td.dispatchMembers().filter { it.first in rdef!!.implDecls } }
                    val own = rdef?.traits.orEmpty().map { it to it.dispatchMembers() } + redone.filter { it.second.isNotEmpty() }
                    val ifaces = listOfNotNull(enumIface) + own.mapNotNull { (td, members) ->
                        val ti = td.node?.let { p.index[it] } ?: return@mapNotNull null
                        RecordClassGen.TraitIface(ClassDesc.of(traitIfaceName(prefix, ti, p)), members.map { (m, k) ->
                            // その型のメンバーの関数（impl let か既定の実装）が d を持てば、直接呼ぶ
                            val decl = rdef!!.implDecls[m] ?: if (rdef.parent?.findMember(m) != null) null else td.defaultDecls[m]
                            val info = (decl?.init as? NodeFunction)?.let { types.directs[it] }?.takeIf { it.chain.size == k }
                            val direct = info?.let {
                                val owner = ClassDesc.of(CakeLinker.unitName(prefix, p.index[it.outer]!!))
                                RecordClassGen.DirectTarget(owner, it.desc(owner), it.paramKinds.dropLast(1).map(::primDesc), primDesc(it.retKind))
                            }
                            val field = if (m in rdef.fieldsFor(td)) n.fields.indexOfFirst { it.first == m } else null
                            RecordClassGen.TraitMethod(m, k - 1, direct.takeIf { field == null }, field, td.isProperty(m))
                        })
                    }
                    out[rc] = RecordClassGen.bytes(rc, shapes.of(n), ifaces, SeqTrait.isSeqRecord(n), rdef?.javaPlan, RecordClasses.superNames(n), rdef?.let { export?.Record(i, it) })
                    n.body?.let { b -> res.regionOf[b]?.let { regionUnit(CakeLinker.unitName(prefix, i), b, it) } }
                }
            }
        }
        p.files.forEachIndexed { i, f -> regionUnit(CakeLinker.fileUnitName(prefix, i), f.ast, res.regionOf[f.ast]!!) }

        // メソッド参照: 1段ずつ引数を受け取る関数を、static メソッド s0, s1, … と invokedynamic で作る
        for ((node, ref) in checker.javaRefs) {
            val i = p.index[node] ?: continue
            val name = refClassName(prefix, i)
            out[name] = cf.build(ClassDesc.of(name)) { cb ->
                cb.withVersion(ClassFile.JAVA_17_VERSION, 0)
                cb.withFlags(ClassFile.ACC_PUBLIC or ClassFile.ACC_FINAL or ClassFile.ACC_SUPER)
                val self = ClassDesc.of(name)
                val n = ref.arity
                for (k in 0 until n) {
                    val type = MethodTypeDesc.of(CD_Object, *List(k + 1) { CD_Object }.toTypedArray())
                    cb.withMethodBody("s$k", type, ClassFile.ACC_PUBLIC or ClassFile.ACC_STATIC) { c ->
                        if (k < n - 1) {
                            // まだ足りない: 受け取った引数を捕まえた次の段の関数を返す
                            for (j in 0..k) c.aload(j)
                            indyStage(c, self, k + 1)
                            c.areturn()
                        } else {
                            refInvoke(c, ref, ClassDesc.of(prefix), i) // 揃った: Java のメソッドを直接呼ぶ
                        }
                    }
                }
            }
        }

        // throws の付いた Java のメソッドの呼び出し: 値か例外を Result に包む static メソッド call
        // （例外を受け止めるとスタックが空になるので、式の途中にその場で書けない）
        for ((node, jc) in checker.javaCalls) {
            if (!JavaArgs.throwing(jc.exec)) continue
            val name = tryClassName(prefix, p.index[node] ?: continue)
            out[name] = cf.build(ClassDesc.of(name)) { cb ->
                cb.withVersion(ClassFile.JAVA_17_VERSION, 0)
                cb.withFlags(ClassFile.ACC_PUBLIC or ClassFile.ACC_FINAL or ClassFile.ACC_SUPER)
                cb.withMethodBody("call", tryCallType(jc, prefix, p), ClassFile.ACC_PUBLIC or ClassFile.ACC_STATIC) { c -> tryCallBody(c, jc, prefix, p) }
            }
        }

        export?.namespaces()?.forEach { (name, members) ->
            out[name] = cf.build(ClassDesc.of(name)) { cb ->
                cb.withVersion(ClassFile.JAVA_17_VERSION, 0)
                cb.withFlags(ClassFile.ACC_PUBLIC or ClassFile.ACC_FINAL or ClassFile.ACC_SUPER)
                members(cb)
            }
        }
        out[prefix] = entryClass(cf, prefix, unitIndices, p, export)
        return CompiledProgram(prefix, out, p, runtimeNames)
    }

    // ---------- 記述子 ----------

    private fun cd(c: Class<*>): ClassDesc = ClassDesc.of(c.name)

    /**
     * 入口のクラス（prefix）: 表 K と A、生成クラスを new する switch、jar の main。
     * 静的初期化で自分を ProgramRegistry に登録するので、実行側は名前で new したりリフレクションを使ったりしない。
     */
    private fun entryClass(cf: ClassFile, prefix: String, unitIndices: List<Int>, p: ProgramAst, export: JavaExport?): ByteArray {
        val self = ClassDesc.of(prefix)
        val hidden = if (export != null) ClassFile.ACC_SYNTHETIC else 0
        val cdEntry = cd(ProgramClasses::class.java)
        val cdUnit = cd(CompiledUnit::class.java)
        val cdTypeObj = cd(CakeTypeObject::class.java)
        val records = p.nodes.withIndex().filter { it.value is NodeRecordType }

        /** i に応じて make(i) を返す switch。どれでもなければ例外 */
        fun switchNew(c: CodeBuilder, slot: Int, cases: List<Int>, make: (Int) -> Unit) {
            val dflt = c.newLabel()
            val labels = cases.map { c.newLabel() }
            c.iload(slot)
            c.lookupswitch(dflt, cases.zip(labels).sortedBy { it.first }.map { (k, l) -> java.lang.classfile.instruction.SwitchCase.of(k, l) })
            cases.zip(labels).forEach { (k, l) -> c.labelBinding(l); make(k); c.areturn() }
            c.labelBinding(dflt)
            c.new_(cd(IllegalStateException::class.java)); c.dup()
            c.invokespecial(cd(IllegalStateException::class.java), INIT_NAME, MTD_void)
            c.athrow()
        }

        return cf.build(self) { cb ->
            cb.withVersion(ClassFile.JAVA_17_VERSION, 0)
            cb.withFlags(ClassFile.ACC_PUBLIC or ClassFile.ACC_FINAL or ClassFile.ACC_SUPER)
            cb.withInterfaceSymbols(cdEntry)
            cb.withField("K", CD_OBJ_ARRAY, ClassFile.ACC_PUBLIC or ClassFile.ACC_STATIC or hidden)
            cb.withField("A", CD_OBJ_ARRAY, ClassFile.ACC_PUBLIC or ClassFile.ACC_STATIC or hidden)
            export?.entryMembers(cb)
            cb.withMethodBody(INIT_NAME, MTD_void, ClassFile.ACC_PUBLIC or hidden) { c ->
                c.aload(0); c.invokespecial(CD_Object, INIT_NAME, MTD_void); c.return_()
            }
            cb.withMethodBody("<clinit>", MTD_void, ClassFile.ACC_STATIC) { c ->
                c.new_(self); c.dup(); c.invokespecial(self, INIT_NAME, MTD_void)
                c.invokestatic(cd(ProgramRegistry::class.java), "register", MethodTypeDesc.of(CD_void, cdEntry))
                c.return_()
            }
            cb.withMethodBody("install", MethodTypeDesc.of(CD_void, CD_OBJ_ARRAY, CD_OBJ_ARRAY), ClassFile.ACC_PUBLIC or hidden) { c ->
                c.aload(1); c.putstatic(self, "K", CD_OBJ_ARRAY)
                c.aload(2); c.putstatic(self, "A", CD_OBJ_ARRAY)
                c.return_()
            }
            cb.withMethodBody("unit", MethodTypeDesc.of(cdUnit, CD_int), ClassFile.ACC_PUBLIC or hidden) { c ->
                switchNew(c, 1, unitIndices) { i ->
                    val cls = ClassDesc.of(CakeLinker.unitName(prefix, i))
                    c.new_(cls); c.dup(); c.invokespecial(cls, INIT_NAME, MTD_void)
                }
            }
            cb.withMethodBody("fileUnit", MethodTypeDesc.of(cdUnit, CD_int), ClassFile.ACC_PUBLIC or hidden) { c ->
                switchNew(c, 1, p.files.indices.toList()) { i ->
                    val cls = ClassDesc.of(CakeLinker.fileUnitName(prefix, i))
                    c.new_(cls); c.dup(); c.invokespecial(cls, INIT_NAME, MTD_void)
                }
            }
            // newRecord(i, type, values): 変換済みの値を、フィールドの JVM の型に合わせて渡して new する
            cb.withMethodBody("newRecord", MethodTypeDesc.of(CD_Object, CD_int, cdTypeObj, CD_OBJ_ARRAY, CD_String, CD_OBJ_ARRAY), ClassFile.ACC_PUBLIC or hidden) { c ->
                // 共通のメンバーがある enum のバリアントは、それを持つ型を継承している
                val variants = p.nodes.filterIsInstance<NodeEnum>().filter { it.base != null }.flatMap { e -> e.variants.map { it.second } }
                switchNew(c, 1, records.map { it.index }) { i ->
                    val node = p.nodes[i] as NodeRecordType
                    val cls = ClassDesc.of(CakeLinker.recordClassName(prefix, i, p))
                    if (node.parent != null || variants.any { it === node }) {
                        c.aload(2); c.aload(3); c.aload(4); c.aload(5)
                        c.invokestatic(cls, RecordClassGen.MAKE, MethodTypeDesc.of(CD_Object, cdTypeObj, CD_OBJ_ARRAY, CD_String, CD_OBJ_ARRAY))
                        return@switchNew
                    }
                    val types = node.fields.map { RecordClassGen.jvmType(it.second) }
                    c.new_(cls); c.dup(); c.aload(2)
                    types.forEachIndexed { j, t ->
                        c.aload(3); c.loadConstant(j as ConstantDesc); c.aaload()
                        val k = ST.ofDesc(t)
                        if (k != null) c.unboxExact(k) else if (t == CD_String) c.checkcast(CD_String)
                    }
                    c.invokespecial(cls, INIT_NAME, MethodTypeDesc.of(CD_void, *(listOf(cdTypeObj) + types).toTypedArray()))
                }
            }
            // jar の Main-Class
            cb.withMethodBody("main", MethodTypeDesc.of(CD_void, CD_String.arrayType()), ClassFile.ACC_PUBLIC or ClassFile.ACC_STATIC) { c ->
                c.new_(self); c.dup(); c.invokespecial(self, INIT_NAME, MTD_void)
                c.aload(0)
                c.invokestatic(cd(CakeLauncher::class.java), "start", MethodTypeDesc.of(CD_void, cdEntry, CD_String.arrayType()))
                c.return_()
            }
        }
    }

    private val CD_OBJ_ARRAY = CD_Object.arrayType()
    private val CD_RUNTIME = cd(CakeRuntime::class.java)
    private val CD_UNIT = cd(CompiledUnit::class.java)
    private val CD_RT = cd(CakeRT::class.java)
    private val CD_ITERATOR = ClassDesc.of("java.util.Iterator")
    private val CD_SCOPE = cd(Scope::class.java)
    private val CD_FASTFN = cd(FastFn::class.java)
    private val CD_FASTINFO = cd(FastFnInfo::class.java)
    private val CD_CAKETYPE = cd(CakeType::class.java)
    private val CD_RTEX = ClassDesc.of("java.lang.RuntimeException")

    private fun mt(ret: ClassDesc, vararg ps: ClassDesc) = MethodTypeDesc.of(ret, *ps)

    private val O = CD_Object
    private val R = CD_RUNTIME

    private val MT_UNIT = mt(O)
    private val MT_EVAL_NODE = mt(O, R, O)
    private val MT_BUILTIN = mt(O, R, O, O)
    private val MT_CLOSURE = mt(O, R, O)
    private val MT_CALL1 = mt(O, O, O, O)
    private val MT_CALLN = mt(O, CD_OBJ_ARRAY, O, O)
    private val MT_BINOP = mt(O, O, O, R, O)
    private val MT_SLOT1 = mt(O, O, R, O)
    private val MT_SLOT2 = mt(O, O, O, R, O)
    private val MT_USE = mt(O, R, O, O)
    private val MT_IF_TEST = mt(CD_boolean, O, CD_boolean, O)
    private val MT_ITER = mt(CD_ITERATOR, O, O)
    private val MT_IS_TRUE = mt(CD_boolean, O)
    private val MT_PUSH = mt(O, R, CD_String, O, CD_boolean)
    private val MT_POP = mt(O, O, R, O)
    private val MT_IDIV = mt(CD_int, CD_int, CD_int, O)
    private val MT_LDIV = mt(ConstantDescs.CD_long, ConstantDescs.CD_long, ConstantDescs.CD_long, O)
    private val CD_MULTIARG = cd(MultiArg::class.java)
    /** 数の変換の組み込みと、その結果の型 */
    private val CONVERSIONS = mapOf("toInt" to ST.INT, "toLong" to ST.LONG, "toFloat" to ST.FLOAT, "toDouble" to ST.DOUBLE,
        "toShort" to ST.SHORT, "toByte" to ST.BYTE, "toChar" to ST.CHAR, "round" to ST.INT)
    private val MT_TO_INT = mt(CD_int, O, O)
    private val S = CD_SCOPE
    private val MT_FAST_INIT = mt(ConstantDescs.CD_void, CD_RUNTIME, CD_SCOPE, CD_OBJ_ARRAY, CD_FASTINFO, CD_CAKETYPE)
    private val MT_FAST_BODY = mt(O, O, CD_SCOPE, O)
    private val MT_SCOPE_OF = mt(CD_SCOPE, CD_RUNTIME)
    private val MT_EVAL_IN = mt(O, CD_RUNTIME, CD_SCOPE, O)
    private val MT_GETVAR_IN = mt(O, CD_SCOPE, O)
    private val MT_SLOT1_IN = mt(O, O, CD_RUNTIME, CD_SCOPE, O)
    private val MT_SLOT2_IN = mt(O, O, O, CD_RUNTIME, CD_SCOPE, O)
    private val MT_USE_IN = mt(O, CD_RUNTIME, CD_SCOPE, O, O)
    private val MT_CLOSURE_IN = mt(O, CD_RUNTIME, CD_SCOPE, O)
    private val MT_PARAM_TYPE = mt(CD_CAKETYPE, CD_RUNTIME, CD_SCOPE, O)
    private val MT_SELF_OF = mt(O, CD_RUNTIME)
    private val MT_NEW_CELL = mt(O, O)
    private val MT_CELL_GET = mt(O, O, O)
    private val MT_DECL_VALUE = mt(O, O, CD_SCOPE, CD_RUNTIME, O)
    private val MT_CELL_DECL = mt(O, O, O, CD_SCOPE, CD_RUNTIME, O)
    private val MT_ASSIGN = mt(O, O, O, O)
    private val MT_IMMUTABLE = mt(CD_RTEX, O)
    private val MT_RET = mt(CD_RTEX, O, O)
    private val MT_SCOPE_RET = mt(CD_RTEX, O, CD_SCOPE, O)
    private val MT_DECLARE_IN = mt(O, CD_SCOPE, CD_String, O)
    private val MT_CHILD_SCOPE = mt(CD_SCOPE, CD_SCOPE)
    private val MT_NATIVE_ERROR = mt(CD_RTEX, ClassDesc.of("java.lang.Throwable"), O)
    private val MT_NON_NULL = mt(O, O)
    private val MT_FAILURE = mt(O, ClassDesc.of("java.lang.Throwable"))
    private val MT_SET_GLOBAL = mt(O, O, CD_RUNTIME, CD_int)
    private val MT_SET_GLOBAL_VAR = mt(O, O, CD_RUNTIME, CD_SCOPE, CD_String, CD_int)
    private val MT_VAR_GET = mt(O, O)
    private val MT_VAR_SET = mt(O, O, O, O)
    private val MT_DOLLAR_APPLY = mt(O, O, O, CD_int, O)
    private val MT_APPLY_SELF = mt(O, O, CD_OBJ_ARRAY, O, O)
    private val MT_FN_OF = mt(cd(CakeFunction::class.java), O, O, CD_int) // CD_CAKEFN はまだ初期化前なので直接
    private val MT_CALL_ERROR = mt(CD_RTEX, ClassDesc.of("java.lang.Throwable"), O)

    /** 任意の Java のクラス（プリミティブ、配列を含む）の記述子 */
    private fun jdesc(c: Class<*>): ClassDesc = ClassDesc.ofDescriptor(c.descriptorString())

    // ---------- メソッド参照（invokedynamic + LambdaMetafactory。javac がラムダを作るのと同じ方法）----------

    private val CD_CAKEFN = cd(CakeFunction::class.java)
    private val MT_JAVA_TYPE = MethodTypeDesc.of(CD_Object, ConstantDescs.CD_Class)
    private val MT_IMPLEMENT_TRAIT = MethodTypeDesc.of(CD_Object, CD_Object, cd(CakeRuntime::class.java), cd(Scope::class.java), CD_Object)
    internal fun traitIfaceName(prefix: String, i: Int, p: ProgramAst) = p.javaNames[i] ?: "$prefix\$T$i"
    internal fun enumIfaceName(prefix: String, i: Int, p: ProgramAst) = p.javaNames[i] ?: "$prefix\$E$i"
    private val MT_DECL_OVERLOAD = MethodTypeDesc.of(CD_Object, CD_Object, cd(CakeRuntime::class.java), cd(Scope::class.java), CD_Object)
    private val MT_CALL_OVERLOADED = MethodTypeDesc.of(CD_Object, cd(CakeRuntime::class.java), cd(Scope::class.java), CD_OBJ_ARRAY, CD_Object)
    private val MT_PARTIAL = MethodTypeDesc.of(CD_Object, CD_Object, CD_OBJ_ARRAY, CD_Object)
    private val MT_TAILCALL = MethodTypeDesc.of(CD_Object, cd(CakeFunction::class.java), CD_Object)
    private val MT_TRAMPOLINE = MethodTypeDesc.of(CD_Object, CD_Object)
    private val MT_SAM = MethodTypeDesc.of(CD_Object, CD_Object) // CakeFunction.run(Object)Object
    private val LMF = ConstantDescs.ofCallsiteBootstrap(
        ClassDesc.of("java.lang.invoke.LambdaMetafactory"), "metafactory", ConstantDescs.CD_CallSite,
        ConstantDescs.CD_MethodType, ConstantDescs.CD_MethodHandle, ConstantDescs.CD_MethodType,
    )

    private fun refClassName(prefix: String, nodeIndex: Int) = "$prefix\$J$nodeIndex"

    private fun tryClassName(prefix: String, nodeIndex: Int) = "$prefix\$X$nodeIndex"

    /** メソッドを持つクラス（super$m なら、親のメソッドをそのまま呼ぶメソッドのある、レコードのクラス）*/
    private fun javaOwner(jc: JavaCall, prefix: String, p: ProgramAst): ClassDesc =
        jc.superOf?.let { ClassDesc.of(CakeLinker.recordClassName(prefix, p.index[it.node!!]!!, p)) } ?: jdesc(jc.exec.declaringClass)

    private fun javaName(jc: JavaCall) = jc.superOf?.let { superBridgeName(it.ancestors().count() - 1, jc.exec.name) } ?: jc.exec.name

    private fun tryCallType(jc: JavaCall, prefix: String, p: ProgramAst): MethodTypeDesc {
        val self = if (jc.exec is Method && !Modifier.isStatic(jc.exec.modifiers)) listOf(javaOwner(jc, prefix, p)) else emptyList()
        return MethodTypeDesc.of(CD_Object, *(self + jc.exec.parameterTypes.map { jdesc(it) }).toTypedArray())
    }

    private fun tryCallBody(c: CodeBuilder, jc: JavaCall, prefix: String, p: ProgramAst) {
        val e = jc.exec
        val od = javaOwner(jc, prefix, p)
        val ps = e.parameterTypes.map { jdesc(it) }.toTypedArray()
        c.trying({ b ->
            if (e is Constructor<*>) { b.new_(od); b.dup() }
            var slot = 0
            for (t in tryCallType(jc, prefix, p).parameterList()) {
                val k = TypeKind.from(t)
                b.loadLocal(k, slot)
                slot += k.slotSize()
            }
            when {
                e is Constructor<*> -> b.invokespecial(od, INIT_NAME, MethodTypeDesc.of(ConstantDescs.CD_void, *ps))
                else -> {
                    val type = MethodTypeDesc.of(jdesc((e as Method).returnType), *ps)
                    val iface = e.declaringClass.isInterface && jc.superOf == null
                    if (Modifier.isStatic(e.modifiers)) b.invokestatic(od, e.name, type, iface)
                    else if (iface) b.invokeinterface(od, e.name, type)
                    else b.invokevirtual(od, javaName(jc), type)
                    toCake(b, e.returnType)
                }
            }
            b.invokestatic(CD_RT, "resultValue", mt(O, O))
            b.areturn()
        }, { cb -> cb.catching(ClassDesc.of("java.lang.Exception")) { h -> h.invokestatic(CD_RT, "resultFailure", MT_FAILURE); h.areturn() } })
    }

    /** スタックの Java の戻り値を Cake の値にする */
    private fun toCake(c: CodeBuilder, t: Class<*>) {
        if (t == Void.TYPE) c.invokestatic(CD_RT, "unit", MT_UNIT)
        else ST.ofClass(t)?.let { c.boxPrim(it) } ?: c.invokestatic(CD_RT, "nonNull", MT_NON_NULL)
    }

    /** スタックの k 個の Object を捕まえた、段 k の関数（CakeFunction）を作る */
    private fun indyStage(c: CodeBuilder, refClass: ClassDesc, k: Int) {
        val captured = List(k) { CD_Object }
        val impl = MethodHandleDesc.ofMethod(
            DirectMethodHandleDesc.Kind.STATIC, refClass, "s$k",
            MethodTypeDesc.of(CD_Object, *(captured + CD_Object).toTypedArray()),
        )
        c.invokedynamic(DynamicCallSiteDesc.of(LMF, "run", MethodTypeDesc.of(CD_CAKEFN, *captured.toTypedArray()), MT_SAM, impl, MT_SAM))
    }

    /** 引数1つで呼べて、戻り値がプリミティブのメソッドは、Java のメソッド参照（Type::m）そのものにできる */
    private fun isDirect(ref: JavaRef): Boolean {
        val m = ref.method
        if (!m.returnType.isPrimitive || m.returnType == Void.TYPE || JavaArgs.throwing(m)) return false
        // 数を取るものは、狭い型の値を広げて渡せるように s0 を通す
        return (ref.form == RefForm.STATIC && m.parameterCount == 1 && !isNumeric(m.parameterTypes[0])) ||
            (ref.form == RefForm.RECEIVER_LAST && m.parameterCount == 0)
    }

    private fun boxedClass(c: Class<*>): Class<*> = if (c.isPrimitive) c.kotlin.javaObjectType else c

    /** Type::m そのものを実装にした関数を作る（引数の変換と戻り値の箱詰めは LambdaMetafactory が行う）*/
    private fun indyDirect(c: CodeBuilder, ref: JavaRef) {
        val m = ref.method
        val owner = m.declaringClass
        val static = Modifier.isStatic(m.modifiers)
        val kind = when {
            static && owner.isInterface -> DirectMethodHandleDesc.Kind.INTERFACE_STATIC
            static -> DirectMethodHandleDesc.Kind.STATIC
            owner.isInterface -> DirectMethodHandleDesc.Kind.INTERFACE_VIRTUAL
            else -> DirectMethodHandleDesc.Kind.VIRTUAL
        }
        val impl = MethodHandleDesc.ofMethod(
            kind, jdesc(owner), m.name,
            MethodTypeDesc.of(jdesc(m.returnType), *m.parameterTypes.map { jdesc(it) }.toTypedArray()),
        )
        val argClass = if (static) boxedClass(m.parameterTypes[0]) else owner
        val instantiated = MethodTypeDesc.of(jdesc(boxedClass(m.returnType)), jdesc(argClass))
        c.invokedynamic(DynamicCallSiteDesc.of(LMF, "run", MethodTypeDesc.of(CD_CAKEFN), MT_SAM, impl, instantiated))
    }

    /** 最後の段: ローカル 0..n-1 の Cake の引数を Java の型にして、メソッドを呼び、Cake の値を返す */
    private fun refInvoke(c: CodeBuilder, ref: JavaRef, holder: ClassDesc, nodeIndex: Int) {
        val m = ref.method
        val owner = m.declaringClass
        val od = jdesc(owner)
        val ps = m.parameterTypes
        val type = MethodTypeDesc.of(jdesc(m.returnType), *ps.map { jdesc(it) }.toTypedArray())
        fun node(b: CodeBuilder) { b.getstatic(holder, "K", CD_OBJ_ARRAY); b.loadConstant(cv(nodeIndex)); b.aaload() }
        fun conv(slot: Int, t: Class<*>) {
            c.aload(slot)
            c.toJavaParam(t) { node(it) }
        }
        val n = ref.arity
        when (ref.form) {
            RefForm.STATIC -> ps.indices.forEach { conv(it, ps[it]) } // 引数なしなら、ダミーの値は使わない
            RefForm.RECEIVER_LAST -> {
                c.aload(n - 1); c.checkcast(od)
                ps.indices.forEach { conv(it, ps[it]) }
            }
            RefForm.BOUND -> {
                c.aload(0); c.checkcast(od)
                ps.indices.forEach { conv(it + 1, ps[it]) }
            }
        }
        val throwing = JavaArgs.throwing(m)
        c.trying({ b ->
            when {
                Modifier.isStatic(m.modifiers) -> b.invokestatic(od, m.name, type, owner.isInterface)
                owner.isInterface -> b.invokeinterface(od, m.name, type)
                else -> b.invokevirtual(od, m.name, type)
            }
        }, { cb ->
            cb.catching(ClassDesc.of("java.lang.Exception")) { h ->
                if (throwing) { h.invokestatic(CD_RT, "resultFailure", MT_FAILURE); h.areturn(); return@catching }
                node(h)
                h.invokestatic(CD_RT, "nativeError", MT_NATIVE_ERROR)
                h.athrow()
            }
        })
        toCake(c, m.returnType)
        if (throwing) c.invokestatic(CD_RT, "resultValue", mt(O, O))
        c.areturn()
    }

    // JDK のメソッド
    private val MT_INT_VALUE = mt(CD_int)
    private val MT_DOUBLE_COMPARE = mt(CD_int, CD_double, CD_double)
    private val MT_BOOL_VALUE = mt(CD_boolean)
    private val MT_STR_OF = mt(CD_String, CD_Object)
    private val MT_STR_CONCAT = mt(CD_String, CD_String)

    private fun cv(v: Any): ConstantDesc = v as ConstantDesc

    private fun isCompare(n: INode) =
        n is NodeLt || n is NodeGt || n is NodeLe || n is NodeGe || n is NodeEq || n is NodeNeq

    private fun stOf(n: INode): ST = when (n) {
        is NodeConst -> when (n.value) {
            is Int -> ST.INT
            is Double -> ST.DOUBLE
            is String -> ST.STRING
            is Boolean -> ST.BOOL
            is Long -> ST.LONG
            is Float -> ST.FLOAT
            else -> ST.ANY
        }
        is NodePlus -> {
            val a = stOf(n.left)
            val b = stOf(n.right)
            when {
                a == ST.STRING && b.known -> ST.STRING
                b == ST.STRING && a.known -> ST.STRING
                a.num && b.num -> ST.promote(a, b)
                else -> ST.ANY
            }
        }
        is NodeMinus, is NodeTimes, is NodeDiv -> {
            n as AbsNodeBinaryOp
            val a = stOf(n.left)
            val b = stOf(n.right)
            when {
                a.num && b.num -> ST.promote(a, b)
                else -> ST.ANY
            }
        }
        else -> if (isCompare(n)) ST.BOOL else ST.ANY
    }

    // ---------- 型検査の結果 ----------

    /** 式と変数の静的な型（型検査器の結果）。プリミティブで持てるかの判断に使う */
    /**
     * 直接呼び出しできる関数（let f: { a, b, c | … } のカリー化の鎖）。
     * paramKinds / retKind は、プリミティブで受け渡すもの（null は Object）。
     */
    private class DirectInfo(
        val outer: NodeFunction,
        val chain: List<NodeFunction>,
        val paramKinds: List<ST?>,
        val retKind: ST?,
        /** d の中ではただの JVM の変数として持つ引数（鎖の内側の関数にだけ捕まえられている CELL）*/
        val localParams: Set<VarInfo>,
    ) {
        fun desc(cls: ClassDesc): MethodTypeDesc =
            MethodTypeDesc.of(primDesc(retKind), *(listOf(cls) + paramKinds.map { primDesc(it) }).toTypedArray())
    }

    private fun primDesc(k: ST?): ClassDesc = k?.takeIf { it.prim }?.desc ?: CD_Object

    /** { a | { b | { c | … } } } の鎖（引数のある関数が1つずつ入れ子になっている部分）*/
    private fun chainOf(f: NodeFunction): List<NodeFunction> {
        val out = arrayListOf(f)
        var cur = f
        while (true) {
            val inner = cur.block.children.singleOrNull() as? NodeFunction ?: break
            if (inner.paramName == null) break
            out += inner
            cur = inner
        }
        return out
    }

    private fun findDirects(checker: CakeTypeChecker, res: Resolution, types: TypeInfo, builtins: Set<String>) {
        for ((node, v) in res.declVar) {
            val d = node as NodeVarDecl
            types.declOf[v] = d
            if (d.mutable) continue
            val f = d.init as? NodeFunction ?: continue
            val chain = chainOf(f)
            // 呼び出しごとの Scope、解釈実行の return、別のメソッドからの return があるものは対象外
            val scopes = chain.map { res.fnOf[it] }
            if (scopes.any { it == null || !it.fast || it.ownFrame || it.scopeReturn || it.token }) continue
            // 鎖の内側の関数（d では作らない）にだけ捕まえられている引数は、d ではセルにしなくてよい
            val links = scopes.drop(1).toSet()
            val localParams = chain.mapNotNull { res.paramVar[it] }.filter { pv ->
                pv.storage == Storage.LOCAL ||
                    (pv.storage == Storage.CELL && res.fnOf.values.none { fs -> pv in fs.captures && fs !in links })
            }.toSet()
            val kinds = chain.map { fn ->
                val pv = res.paramVar[fn] ?: return@map null
                if (pv !in localParams) null
                else stOfTy(types.vars[pv])?.takeIf { it.prim }
            }
            var t: Ty? = checker.nodeTypes[f]
            repeat(chain.size) { t = (t?.let { prune(it) } as? TFun)?.r }
            val ret = stOfTy(t)?.takeIf { it.prim && chain.last().block.children.isNotEmpty() }
            types.directs[f] = DirectInfo(f, chain, kinds, ret, localParams)
        }
        // プリミティブで返すメソッドは、ほかの関数への末尾呼び出しでスタックを積む（TailCall を返せない）。
        // 呼んだ先から自分に戻ってくるかもしれない関数は、Object で返す
        val calls = IdentityHashMap<NodeFunction, List<NodeFunction?>>() // null は、コンパイル時に決まらない呼び先
        fun callsOf(f: NodeFunction) = calls.getOrPut(f) { tailTargets(f, res, types, builtins) }
        fun returnsTo(f: NodeFunction): Boolean {
            val seen: MutableSet<NodeFunction> = java.util.Collections.newSetFromMap(IdentityHashMap())
            val todo = ArrayDeque<NodeFunction?>(callsOf(f).filter { it !== f }) // 自分への呼び出しはループになる
            while (todo.isNotEmpty()) {
                val g = todo.removeLast() ?: return true
                if (g === f) return true
                if (seen.add(g)) todo += callsOf(g)
            }
            return false
        }
        for ((f, d) in types.directs.entries.toList())
            if (d.retKind != null && returnsTo(f)) types.directs[f] = DirectInfo(d.outer, d.chain, d.paramKinds, null, d.localParams)
    }

    /** 関数の本体の最後の式 n から、末尾位置の呼び出しを集める（if と match は枝の最後）*/
    private fun tailCalls(n: INode, res: Resolution, builtins: Set<String>, found: (NodeCall) -> Unit) {
        if (n !is NodeCall || n in res.interp) return
        if (res.matchVars[n] != null) { // match の各枝の値
            (n.target as NodeMatch).arms.forEach { (_, body) ->
                (if (body is NodeBlock) body.children.lastOrNull() else body)?.let { tailCalls(it, res, builtins, found) }
            }
            return
        }
        val s = CakeLinker.ifShape(n, builtins)
        if (s != null) {
            s.thenFn.block.children.lastOrNull()?.let { tailCalls(it, res, builtins, found) }
            s.elseFn?.block?.children?.lastOrNull()?.let { tailCalls(it, res, builtins, found) }
            return
        }
        if (CakeLinker.forShape(n, builtins) != null || CakeLinker.loopShape(n, builtins) != null) return
        found(n)
    }

    /** f が末尾で呼ぶ、let で定義した関数。引数や var の関数など、決まらないものは null。組み込みの関数と型は入れない */
    private fun tailTargets(f: NodeFunction, res: Resolution, types: TypeInfo, builtins: Set<String>): List<NodeFunction?> {
        val out = ArrayList<NodeFunction?>()
        chainOf(f).last().block.children.lastOrNull()?.let { last ->
            tailCalls(last, res, builtins) { n ->
                val v = (n.target as? NodeVar)?.let { res.varRef[it] } ?: return@tailCalls
                val d = types.declOf[v]
                when (val init = d?.takeIf { !it.mutable && it.typeArgs.isEmpty() }?.init) {
                    is NodeFunction -> out += init
                    is NodeMatch -> out += init.lambda
                    else -> out += null
                }
            }
        }
        return out
    }

    private class TypeInfo(checker: CakeTypeChecker, res: Resolution, private val shapes: RecordShapes) {
        val directs = IdentityHashMap<NodeFunction, DirectInfo>()
        val overloadTarget: Map<NodeCall, NodeVarDecl> = checker.overloadCalls
        val traitCalls: Map<NodeDollar, TraitCall> = checker.traitCalls
        val matchChecked: Set<NodeMatch> = checker.matchChecked
        val subjectChoice: Map<NodeDollarSubject, Int> = checker.subjectChoice
        val patternVariants: Map<Pattern.Variant, TRecordDef> = checker.patternVariants
        val copyDefs: Map<NodeCopy, TRecordDef> = checker.copyDefs
        val boxSites: Map<INode, String> = checker.boxSites()
        val boxKind: (Ty?) -> String? = checker::boxKind
        val guarded: Set<NodeFunction> = checker.guarded
        val mayFail: (Ty?) -> Boolean = checker::mayFail
        val seqMembers: Map<NodeDollar, String> = checker.seqMembers
        val declOf = IdentityHashMap<VarInfo, NodeVarDecl>()
        val nodes = checker.nodeTypes
        val javaCalls = checker.javaCalls
        val javaRefs = checker.javaRefs
        val javaPartials = checker.javaPartials
        val javaFields = checker.javaFields
        val recordDefs: Map<NodeRecordType, TRecordDef> = checker.recordDefs
        val recordFields = checker.recordFields
        /** レコードの i 番目のフィールドの、JVM のフィールド */
        fun slotOf(rf: RecordField): RecordShape.Slot = shapes.of(rf.record).fields[rf.index]
        val dollarMembers = checker.dollarMembers
        val vars = IdentityHashMap<VarInfo, Ty>()

        init {
            for ((node, v) in res.declVar) checker.declTypes[node as NodeVarDecl]?.let { vars[v] = it }
            for ((fn, v) in res.paramVar) checker.paramTypes[fn]?.let { vars[v] = it }
        }
    }

    private fun stOfTy(t: Ty?): ST? = when (val x = t?.let { prune(it) }) {
        is TCon -> ST.ofName(x.name)
        else -> null
    }

    // ---------- 1つのメソッドのコード生成 ----------

    /** 生成中のメソッドの情報 */
    private class MethodCtx(val fn: FnScope, val fast: Boolean) {
        val local = IdentityHashMap<VarInfo, Int>()      // 変数（LOCAL は値、CELL はセル、VALUE は値）
        val prim = IdentityHashMap<VarInfo, ST>()        // プリミティブで持つ LOCAL（int / double / boolean）
        val typeLocal = IdentityHashMap<VarInfo, Int>()  // var の型（代入の検査用）
        var envIndex: Map<Any, Int> = emptyMap()          // 捕まえた変数とトークン → env の番号
        var rtSlot = 1
        var envSlot = -1
        var curSlot = -1                                  // 今のスコープ（JVM の変数方式のとき）
        var tokSlot = -1
        var retKind: ST? = null                           // プリミティブで返すメソッド（直接呼び出しの d）
        var dlocal: Set<VarInfo> = emptySet()             // d の中で JVM の変数として持つ引数（本来は CELL）
        fun isLocal(v: VarInfo) = v.storage == Storage.LOCAL || v in dlocal
    }

    private class Gen(
        val c: CodeBuilder,
        val p: ProgramAst,
        val res: Resolution,
        val types: TypeInfo,
        val prefix: String,
        val builtins: Set<String>,
        val ctx: MethodCtx,
    ) {
        private var kSlot = -1
        private var aSlot = -1

        // ---- 末尾呼び出し ----
        // インタプリタと同じく、関数の最後の呼び出し（if の枝の最後を含む）は、スタックを積まずに呼ぶ。
        //   自分自身への直接呼び出し（d の中）… 引数を入れ替えてメソッドの先頭へ戻る（ループ）
        //   それ以外 … TailCall を返し、FastFn.run がまとめて実行する（tailObjOk のときだけ）
        private val tailNodes: MutableSet<INode> = java.util.Collections.newSetFromMap(IdentityHashMap())
        private var tailObjOk = false
        private var selfLoop: DirectInfo? = null
        private var loopTop: java.lang.classfile.Label? = null

        /** 関数の本体の最後の式から、末尾位置の呼び出しを集める */
        private fun markTail(n: INode) {
            tailCalls(n, res, builtins) { tailNodes += it }
        }

        /** 外側の関数への return を受け止める関数では、末尾呼び出しをしない（抜けた後に return が来るため） */
        private fun tcoAllowed(fs: FnScope): Boolean = !fs.token && !fs.scopeReturn && !fs.ownFrame

        private fun tables() {
            val holder = ClassDesc.of(prefix)
            kSlot = c.allocateLocal(TypeKind.REFERENCE)
            aSlot = c.allocateLocal(TypeKind.REFERENCE)
            c.getstatic(holder, "K", CD_OBJ_ARRAY); c.astore(kSlot)
            c.getstatic(holder, "A", CD_OBJ_ARRAY); c.astore(aSlot)
        }

        /** 領域のメソッド eval(CakeRuntime): 引数 0 = this, 1 = CakeRuntime。変数は名前でスコープに置く */
        fun regionBody(n: INode, fn: NodeFunction? = null) {
            ctx.rtSlot = 1
            tables()
            if (ctx.fast) {
                // JVM の変数方式の領域: 今のスコープ（ファイルや namespace のスコープ）を始めに1回だけ引く
                ctx.curSlot = c.allocateLocal(TypeKind.REFERENCE)
                rt(); call("scopeOf", MT_SCOPE_OF); c.astore(ctx.curSlot)
            }
            // Self は、本体の始めに1回だけ引いて JVM の変数に置く（中の関数は env で受け取る）
            res.selfVar[ctx.fn]?.takeIf { it.used }?.let { v ->
                rt(); call("selfOf", MT_SELF_OF)
                val slot = c.allocateLocal(TypeKind.REFERENCE)
                c.astore(slot)
                ctx.local[v] = slot
            }
            guard(fn) { expr(n); c.areturn() }
        }

        /** 戻り値の型が Result の関数の本体: 中で起きた例外を Error にして返す */
        private fun guard(fn: NodeFunction?, body: () -> Unit) {
            if (fn == null || fn !in types.guarded) { body(); return }
            val from = c.newBoundLabel()
            body()
            val to = c.newBoundLabel()
            c.exceptionCatch(from, to, c.newBoundLabel(), ClassDesc.of("java.lang.Exception"))
            call("resultFailure", MT_FAILURE)
            c.areturn()
        }

        /** FastFn.body(Object arg, Scope frame, Object tok): 変数は JVM のローカル */
        fun fastBody(fn: NodeFunction) {
            ctx.curSlot = 2
            ctx.tokSlot = 3
            ctx.rtSlot = c.allocateLocal(TypeKind.REFERENCE)
            c.aload(0); c.getfield(CD_FASTFN, "rt", CD_RUNTIME); c.astore(ctx.rtSlot)
            ctx.envSlot = c.allocateLocal(TypeKind.REFERENCE)
            c.aload(0); c.getfield(CD_FASTFN, "env", CD_OBJ_ARRAY); c.astore(ctx.envSlot)
            ctx.envIndex = res.envOf(ctx.fn).withIndex().associate { (i, x) -> x to i }
            tables()
            bindParam(res.paramVar[fn]!!, fn.paramName ?: "it", fn) { c.aload(1); boxParam(res.paramVar[fn]!!) }
            if (tcoAllowed(ctx.fn)) {
                tailObjOk = true
                fn.block.children.lastOrNull()?.let(::markTail)
            }
            guard(fn) { blockBody(fn.block); c.areturn() }
        }

        /** 式の静的な型（型検査の結果。なければ定数から） */
        private fun st(n: INode): ST = stOfTy(types.nodes[n]) ?: stOf(n)

        /** プリミティブで持つ変数なら、その種類 */
        private fun primOf(v: VarInfo): ST? {
            if (!ctx.fast || !ctx.isLocal(v)) return null
            return stOfTy(types.vars[v])?.takeIf { it.prim }
        }

        private fun primVar(n: INode): Pair<VarInfo, ST>? {
            if (n !is NodeVar) return null // 代入（NodeAssign）は読み出しではない
            val v = res.varRef[n] ?: return null
            if (!ctx.isLocal(v)) return null
            val k = ctx.prim[v] ?: return null
            return v to k
        }

        /** static d(外側の関数, 引数…): 鎖の引数をまとめて受け取り、いちばん内側の本体を実行する */
        fun directBody(info: DirectInfo) {
            ctx.retKind = info.retKind
            ctx.dlocal = info.localParams
            ctx.rtSlot = c.allocateLocal(TypeKind.REFERENCE)
            c.aload(0); c.getfield(CD_FASTFN, "rt", CD_RUNTIME); c.astore(ctx.rtSlot)
            ctx.envSlot = c.allocateLocal(TypeKind.REFERENCE)
            c.aload(0); c.getfield(CD_FASTFN, "env", CD_OBJ_ARRAY); c.astore(ctx.envSlot)
            ctx.curSlot = c.allocateLocal(TypeKind.REFERENCE)
            c.aload(0); c.getfield(CD_FASTFN, "scope", CD_SCOPE); c.astore(ctx.curSlot)
            ctx.envIndex = res.envOf(res.fnOf[info.outer]!!).withIndex().associate { (i, x) -> x to i }
            tables()
            // 引数: 0 番は外側の関数、1 番から各段の引数
            var slot = 1
            info.chain.forEachIndexed { i, fn ->
                val pv = res.paramVar[fn]!!
                val kind = info.paramKinds[i]
                if (kind != null) {
                    ctx.local[pv] = slot
                    ctx.prim[pv] = kind
                    slot += kind.width
                } else {
                    val s = slot++
                    when (if (ctx.isLocal(pv)) Storage.LOCAL else pv.storage) {
                        Storage.LOCAL -> ctx.local[pv] = s
                        Storage.CELL -> {
                            c.aload(s); boxParam(pv); call("newCell", MT_NEW_CELL)
                            val cs = c.allocateLocal(TypeKind.REFERENCE)
                            c.astore(cs)
                            ctx.local[pv] = cs
                        }
                        else -> error("直接呼び出しの引数は LOCAL か CELL です")
                    }
                }
            }
            val body = info.chain.last().block
            val kind = info.retKind
            // 自分への末尾呼び出しはループにする（引数がすべて JVM の変数のとき）
            if (info.chain.all { ctx.isLocal(res.paramVar[it]!!) }) {
                selfLoop = info
                body.children.lastOrNull()?.let(::markTail)
            }
            if (kind == null && info.chain.all { tcoAllowed(res.fnOf[it]!!) }) {
                tailObjOk = true
                body.children.lastOrNull()?.let(::markTail)
            }
            loopTop = c.newLabel().also { c.labelBinding(it) }
            for (fn in info.chain) {
                val pv = res.paramVar[fn]!!
                if (ctx.isLocal(pv) && ctx.prim[pv] == null && types.boxKind(types.vars[pv]) != null) {
                    val s = ctx.local[pv]!!
                    c.aload(s); boxParam(pv); c.astore(s)
                }
            }
            if (kind != null) {
                allocBlockVars(body)
                body.children.forEachIndexed { i, ch ->
                    if (i < body.children.size - 1) { ignoreValue(ch); expr(ch); discard(ch) }
                    else primValue(ch, kind) { expr(ch) }
                }
                c.return_(kind.tk)
            } else guard(info.chain.last()) { blockBody(body); c.areturn() }
        }

        private fun idx(n: INode): Int = p.index[n] ?: error("索引にないノードです: ${n.javaClass.simpleName}")
        /** レコードの型のノードの JVM のクラス（組み込みの Maybe は Kotlin のクラス）*/
        private fun recordClassFor(n: NodeRecordType): ClassDesc? = when {
            n === BuiltinMaybe.valueNode -> ClassDesc.of(MaybeValue::class.java.name)
            n === BuiltinMaybe.nullNode -> ClassDesc.of(MaybeNull::class.java.name)
            n === BuiltinResult.valueNode -> ClassDesc.of(ResultValue::class.java.name)
            n === BuiltinResult.errorNode -> ClassDesc.of(ResultError::class.java.name)
            else -> p.index[n]?.let { ClassDesc.of(CakeLinker.recordClassName(prefix, it, p)) }
        }
        private fun k(n: INode) { c.aload(kSlot); c.loadConstant(cv(idx(n))); c.aaload() }
        private fun a(n: INode) { c.aload(aSlot); c.loadConstant(cv(idx(n))); c.aaload() }
        private fun rt() { c.aload(ctx.rtSlot) }
        private fun call(name: String, type: MethodTypeDesc) { c.invokestatic(CD_RT, name, type) }
        private fun unitValue() = call("unit", MT_UNIT)

        /** 今のスコープ（名前で引く変数、解釈実行のノード、組み込み以外の変数の読み出しに使う） */
        private fun cur() {
            if (ctx.fast) c.aload(ctx.curSlot) else { rt(); call("scopeOf", MT_SCOPE_OF) }
        }

        // ---- 変数 ----

        /** 捕まえたもの（セル、Self、トークン）を積む */
        private fun loadCapture(x: Any) {
            if (x is VarInfo) ctx.local[x]?.let { c.aload(it); return }
            if (x is TokenOf && x.fn === ctx.fn) { c.aload(ctx.tokSlot); return }
            val i = ctx.envIndex[x] ?: error("捕まえていない変数です: $x")
            c.aload(ctx.envSlot); c.loadConstant(cv(i)); c.aaload()
        }

        /** posNode は型が合わないときのエラーの位置。primInt があれば int のまま受け取る（irange の for） */
        private fun bindParam(v: VarInfo, name: String, posNode: INode, primInt: (() -> Unit)? = null, value: () -> Unit) {
            val kind = primOf(v)
            if (kind != null) {
                val slot = c.allocateLocal(kind.tk)
                when {
                    primInt != null && ST.INT.widensTo(kind) -> { primInt(); c.convertPrim(ST.INT, kind) }
                    else -> { value(); k(posNode); unboxTo(kind) }
                }
                storePrim(kind, slot)
                ctx.local[v] = slot
                ctx.prim[v] = kind
                return
            }
            when (v.storage) {
                Storage.LOCAL -> {
                    value()
                    val slot = c.allocateLocal(TypeKind.REFERENCE)
                    c.astore(slot)
                    ctx.local[v] = slot
                }
                Storage.CELL -> {
                    value()
                    call("newCell", MT_NEW_CELL)
                    val slot = c.allocateLocal(TypeKind.REFERENCE)
                    c.astore(slot)
                    ctx.local[v] = slot
                }
                Storage.SCOPE -> {
                    cur(); c.loadConstant(cv(name)); value()
                    call("declareIn", MT_DECLARE_IN)
                    c.pop()
                }
                Storage.VALUE, Storage.GLOBAL -> error("引数が ${v.storage} になることはありません")
            }
        }

        /** ブロックの入口: このブロックで宣言する変数の場所を用意してから、文を順に実行する */
        private fun blockBody(b: NodeBlock) {
            allocBlockVars(b)
            block(b.children)
        }

        /** ブロックで宣言する変数の場所を用意する */
        private fun allocBlockVars(b: NodeBlock) {
            for (v in res.blockVars[b].orEmpty()) {
                val kind = primOf(v)
                if (kind != null) {
                    val slot = c.allocateLocal(kind.tk)
                    c.zero(kind); storePrim(kind, slot)
                    ctx.local[v] = slot
                    ctx.prim[v] = kind
                    continue
                }
                when (v.storage) {
                    Storage.LOCAL -> {
                        val slot = c.allocateLocal(TypeKind.REFERENCE)
                        c.aconst_null(); c.astore(slot)
                        ctx.local[v] = slot
                        if (v.mutable) {
                            val ts = c.allocateLocal(TypeKind.REFERENCE)
                            c.aconst_null(); c.astore(ts)
                            ctx.typeLocal[v] = ts
                        }
                    }
                    Storage.CELL -> {
                        c.aconst_null(); call("newCell", MT_NEW_CELL)
                        val slot = c.allocateLocal(TypeKind.REFERENCE)
                        c.astore(slot)
                        ctx.local[v] = slot
                    }
                    else -> {}
                }
            }
        }

        private fun jvmVar(v: VarInfo?): VarInfo? =
            v?.takeIf { it.storage != Storage.SCOPE && (ctx.fast || it.storage == Storage.VALUE) }

        private fun varNode(n: NodeVar) {
            res.varRef[n]?.takeIf { it.storage == Storage.GLOBAL }?.let { v ->
                if (v.mutable) {
                    // var: 表の Variable から読む（宣言の前なら名前で引いて、通常のエラーにする）
                    val end = c.newLabel()
                    val byName = c.newLabel()
                    rt(); c.getfield(CD_RUNTIME, "cakeGlobals", CD_OBJ_ARRAY); c.loadConstant(cv(v.globalIndex)); c.aaload()
                    c.dup(); c.ifnull(byName)
                    call("varGet", MT_VAR_GET)
                    c.goto_(end)
                    c.labelBinding(byName)
                    c.pop()
                    cur(); k(n); call("getVarIn", MT_GETVAR_IN)
                    c.labelBinding(end)
                } else {
                    emitGlobal(v.globalIndex) { cur(); k(n); call("getVarIn", MT_GETVAR_IN) }
                }
                return
            }
            primVar(n)?.let { (v, kind) ->
                loadPrim(kind, ctx.local[v]!!)
                box(kind)
                return
            }
            val v = jvmVar(res.varRef[n])
            when {
                v != null -> when (if (ctx.isLocal(v)) Storage.LOCAL else v.storage) {
                    Storage.LOCAL -> c.aload(ctx.local[v] ?: error("変数の場所がありません: ${v.name}"))
                    Storage.CELL -> { loadCapture(v); k(n); call("cellGet", MT_CELL_GET) }
                    else -> loadCapture(v) // Self
                }
                n.name in builtins -> { rt(); a(n); k(n); call("builtin", MT_BUILTIN) }
                else -> { cur(); k(n); call("getVarIn", MT_GETVAR_IN) }
            }
        }

        private fun declNode(n: NodeVarDecl) {
            if (n.typeArgs.isNotEmpty()) { overloadDecl(n); return }
            val v = res.declVar[n]?.takeIf { ctx.fast && it.storage != Storage.SCOPE }
            val kind = v?.let { ctx.prim[it] }
            if (v != null && kind != null) {
                // プリミティブ: 型の分かる式はそのまま計算し、分からないものは変換・検査してから取り出す
                primValue(n.init, kind) {
                    expr(n.init); cur(); rt(); k(n); call("declValue", MT_DECL_VALUE)
                }
                val slot = ctx.local[v]!!
                storePrim(kind, slot)
                loadPrim(kind, slot)
                box(kind)
                return
            }
            expr(n.init)
            when {
                v != null && v.storage == Storage.LOCAL -> {
                    cur(); rt(); k(n); call("declValue", MT_DECL_VALUE)
                    c.dup(); c.astore(ctx.local[v]!!)
                    if (n.mutable) {
                        c.dup(); cur(); rt(); k(n); call("declType", MT_DECL_VALUE)
                        c.astore(ctx.typeLocal[v]!!)
                    }
                }
                v != null && v.storage == Storage.CELL -> { loadCapture(v); cur(); rt(); k(n); call("cellDecl", MT_CELL_DECL) }
                else -> {
                    rt(); cur(); a(n); call("slot1In", MT_SLOT1_IN) // 名前でスコープに宣言
                    res.declVar[n]?.takeIf { it.storage == Storage.GLOBAL }?.let { g ->
                        if (g.mutable) { // var: 宣言した Variable を表に入れる
                            rt(); cur(); c.loadConstant(cv(n.name)); c.loadConstant(cv(g.globalIndex))
                            call("setGlobalVar", MT_SET_GLOBAL_VAR)
                        } else {
                            rt(); c.loadConstant(cv(g.globalIndex)); call("setGlobal", MT_SET_GLOBAL) // 表にも入れる
                        }
                    }
                }
            }
        }

        private fun assignNode(n: NodeAssign) {
            val v = res.varRef[n]?.takeIf { ctx.fast && (it.storage == Storage.LOCAL || it.storage == Storage.CELL) }
            val kind = v?.let { ctx.prim[it] }
            if (v != null && kind != null) {
                if (!v.mutable) {
                    expr(n.valueNode); k(n); call("immutable", MT_IMMUTABLE); c.athrow()
                    return
                }
                primValue(n.valueNode, kind) { expr(n.valueNode) }
                val slot = ctx.local[v]!!
                storePrim(kind, slot)
                loadPrim(kind, slot)
                box(kind)
                return
            }
            val g = res.varRef[n]?.takeIf { it.storage == Storage.GLOBAL && it.mutable }
            if (g != null) {
                // ファイルの直下の var: 表の Variable に直接代入する（宣言の前なら名前で）
                expr(n.valueNode)
                val end = c.newLabel()
                val byName = c.newLabel()
                rt(); c.getfield(CD_RUNTIME, "cakeGlobals", CD_OBJ_ARRAY); c.loadConstant(cv(g.globalIndex)); c.aaload()
                c.dup(); c.ifnull(byName)
                k(n); call("varSet", MT_VAR_SET)
                c.goto_(end)
                c.labelBinding(byName)
                c.pop()
                rt(); cur(); a(n); call("slot1In", MT_SLOT1_IN)
                c.labelBinding(end)
                return
            }
            expr(n.valueNode)
            when {
                v == null -> { rt(); cur(); a(n); call("slot1In", MT_SLOT1_IN) }
                !v.mutable -> { k(n); call("immutable", MT_IMMUTABLE); c.athrow() }
                v.storage == Storage.LOCAL -> {
                    c.aload(ctx.typeLocal[v]!!); k(n); call("assignLocal", MT_ASSIGN)
                    c.dup(); c.astore(ctx.local[v]!!)
                }
                else -> { loadCapture(v); k(n); call("assignCell", MT_ASSIGN) }
            }
        }

        private fun returnNode(n: NodeReturn) {
            val ri = res.rets[n]
            fun value() { n.value?.let { expr(it) } ?: unitValue() }
            if (ctx.fast && ri != null) {
                when (ri.kind) {
                    RetKind.DIRECT -> {
                        val k = ctx.retKind
                        if (k != null && n.value != null) { primValue(n.value, k) { expr(n.value) }; c.return_(k.tk) }
                        else { value(); c.areturn() }
                        return
                    }
                    RetKind.TOKEN -> { value(); loadCapture(TokenOf(ri.target!!)); call("ret", MT_RET); c.athrow(); return }
                    RetKind.SCOPE -> { value(); cur(); k(n); call("scopeReturn", MT_SCOPE_RET); c.athrow(); return }
                    RetKind.INTERP -> {}
                }
            }
            // 解釈実行の return（スコープの戻り先へ）
            if (n.value == null) { rt(); cur(); k(n); call("evalNodeIn", MT_EVAL_IN) }
            else { expr(n.value); rt(); cur(); a(n); call("slot1In", MT_SLOT1_IN) }
        }

        private fun closureNode(n: NodeFunction) {
            val fs = res.fnOf[n]
            if (fs == null || !fs.fast) { rt(); cur(); a(n); call("closureIn", MT_CLOSURE_IN); return }
            val cls = ClassDesc.of(CakeLinker.unitName(prefix, idx(n)))
            c.new_(cls)
            c.dup()
            rt()
            cur()
            val env = res.envOf(fs)
            c.loadConstant(cv(env.size))
            c.anewarray(CD_Object)
            env.forEachIndexed { i, x ->
                c.dup(); c.loadConstant(cv(i)); loadCapture(x); c.aastore()
            }
            a(n); c.checkcast(CD_FASTINFO)
            rt(); cur(); a(n); call("fnParamType", MT_PARAM_TYPE)
            c.invokespecial(cls, INIT_NAME, MT_FAST_INIT)
        }

        // 式を1つ計算して、結果（Object）をスタックに積む
        fun expr(n: INode) {
            exprValue(n)
            types.boxSites[n]?.let { boxMaybe(it) } // 関数の戻り値の型が Maybe など
        }

        private fun boxMaybe(kind: String) {
            c.loadConstant(cv(kind))
            if ('U' in kind) { rt(); c.aload(kSlot); call("boxUser", mt(O, O, CD_String, R, CD_OBJ_ARRAY)) } // Box を実装した型
            else call("boxMaybe", mt(O, O, CD_String))
        }

        /** スタックの、文 n の値を捨てる。失敗した Result なら警告する */
        private fun discard(n: INode?) {
            if ((n is NodeCall || n is NodeDollar) && types.mayFail(types.nodes[n])) { rt(); k(n!!); call("dropped", mt(CD_void, O, R, O)) }
            else c.pop()
        }

        /** 型が Maybe の引数の値がスタックにあれば、包む */
        private fun boxParam(v: VarInfo) { types.boxKind(types.vars[v])?.let { boxMaybe(it) } }

        private fun exprValue(n: INode) {
            when {
                n in res.interp -> { rt(); cur(); k(n); call("evalNodeIn", MT_EVAL_IN) } // 丸ごと解釈実行
                n is NodeVar && (n.findRoot || n.typeArgs != null) -> { rt(); cur(); k(n); call("evalNodeIn", MT_EVAL_IN) }
                n is NodeClassRef && n.paramNodes == null && constantClass(n.className) -> {
                    c.loadConstant(ClassDesc.of(n.className)) // クラスは定数（名前で探さない）
                    call("javaType", MT_JAVA_TYPE)
                }
                n is NodeQuestion -> questionNode(n)
                n is NodeDollarSubject && types.subjectChoice[n] != null -> expr(if (types.subjectChoice[n] == 0) n.self else n.it)
                n is NodeConst -> const(n)
                n is NodeBlock -> if (ctx.fast) blockBody(n) else block(n.children)
                n is NodeFunction -> closureNode(n)
                n is NodeCall && conversion(n) != null -> { val t = CONVERSIONS[(n.target as NodeVar).name]!!; prim(n, t); box(t) }
                n is NodeCall && res.matchVars[n] != null -> matchNode(n)
                n is NodeMatch -> closureNode(n.lambda) // 値として使う match
                n is NodeCall -> callNode(n)
                n is NodeVar -> varNode(n)
                n is NodeVarDecl -> declNode(n)
                n is NodeAssign -> assignNode(n)
                n is NodeReturn -> returnNode(n)
                n is AbsNodeBinaryOp -> binop(n)
                n is NodeLogic -> { logic(n); box(ST.BOOL) }
                n is NodeCopy -> { copyTypeOrNull(n); copyValues(n); k(n); call("copyFn", mt(O, O, CD_OBJ_ARRAY, O)) }
                n is NodeNestedCopy -> { expr(n.copy); call("nestedCopy", mt(O, O)) }
                n is NodeNamespace -> { rt(); cur(); a(n); call("evalNodeIn", MT_EVAL_IN) }
                n is NodeRecordType && (n.body != null || n.parent != null) -> {
                    rt(); cur(); a(n); call("evalNodeIn", MT_EVAL_IN)
                    n.parent?.let { expr(it.fn); call("withSuper", mt(O, O, O)) }
                    types.recordDefs[n]?.javaCtor?.let { k -> // Java の親のコンストラクタが静的に決まった
                        c.loadConstant(cv(JavaInherit.descriptor(k.parameterTypes)))
                        c.loadConstant(cv(k.parameterCount)); c.anewarray(ConstantDescs.CD_Class)
                        k.parameterTypes.forEachIndexed { i, p ->
                            c.dup(); c.loadConstant(cv(i)); c.loadConstant(jdesc(p.boxed())); c.aastore()
                        }
                        call("withConstructor", mt(O, O, CD_String, ConstantDescs.CD_Class.arrayType()))
                    }
                }
                n is NodeTrait || n is NodeEnum -> { rt(); cur(); a(n); call("evalNodeIn", MT_EVAL_IN) } // 本体はコンパイル済み
                n is NodeImpl -> implNode(n)
                n is NodeUse -> { rt(); cur(); a(n); k(n); call("useIn", MT_USE_IN) }
                n is NodeDollar && types.javaCalls[n] != null -> emitJavaCall(types.javaCalls[n]!!, n, null)
                n is NodeMember && types.javaFields[n] != null -> emitField(types.javaFields[n]!!, null)
                n is NodeMember && res.memberGlobal[n] != null ->
                    emitGlobal(res.memberGlobal[n]!!.globalIndex) { slotPath(n) } // 初期化前なら普通に引く
                n is NodeDollar && types.recordFields[n] != null -> emitRecordField(n, types.recordFields[n]!!, null)
                n is NodeDollar && types.traitCalls[n]?.selfChain == 1 -> traitDollar(n, types.traitCalls[n]!!)
                n is NodeDollar && types.seqMembers[n]?.let { SeqOps.table[it]!!.arity == 1 } == true -> seqCall(n, n, emptyList())
                n is NodeDollar && dollarGlobal(n) != null -> emitDollarMember(n, dollarGlobal(n)!!)
                (n is NodeMember || n is NodeDollar) && types.javaRefs[n] != null -> emitRefValue(n, types.javaRefs[n]!!)
                else -> {
                    val cs = CakeLinker.slotChildren(n)
                    when (cs?.size) {
                        1 -> { expr(cs[0]); rt(); cur(); a(n); call("slot1In", MT_SLOT1_IN) }
                        2 -> { expr(cs[0]); expr(cs[1]); rt(); cur(); a(n); call("slot2In", MT_SLOT2_IN) }
                        else -> { rt(); cur(); k(n); call("evalNodeIn", MT_EVAL_IN) } // 解釈実行
                    }
                }
            }
        }

        private fun const(n: NodeConst) {
            when (val v = n.value) {
                is Int -> { c.loadConstant(cv(v)); c.invokestatic(CD_Integer, "valueOf", mt(CD_Integer, CD_int)) }
                is Double -> { c.loadConstant(cv(v)); c.invokestatic(CD_Double, "valueOf", mt(CD_Double, CD_double)) }
                is String -> c.loadConstant(cv(v))
                is Boolean -> c.getstatic(CD_Boolean, if (v) "TRUE" else "FALSE", CD_Boolean)
                is Long -> { c.loadConstant(cv(v)); c.boxPrim(ST.LONG) }
                is Float -> { c.loadConstant(cv(v)); c.boxPrim(ST.FLOAT) }
                else -> { rt(); cur(); k(n); call("evalNodeIn", MT_EVAL_IN) }
            }
        }

        // ---- 演算（型が分かるものは JVM の命令に、分からないものは実行時に Int を判定）----

        private fun boxInt() = c.boxPrim(ST.INT)
        private fun unboxInt() { c.checkcast(CD_Integer); c.invokevirtual(CD_Integer, "intValue", MT_INT_VALUE) }

        private fun binop(n: AbsNodeBinaryOp) {
            when {
                isCompare(n) -> {
                    // 比較の結果は必ず Boolean
                    val f = c.newLabel()
                    val end = c.newLabel()
                    condInt(n)
                    c.ifeq(f)
                    c.getstatic(CD_Boolean, "TRUE", CD_Boolean)
                    c.goto_(end)
                    c.labelBinding(f)
                    c.getstatic(CD_Boolean, "FALSE", CD_Boolean)
                    c.labelBinding(end)
                }
                st(n).num || st(n) == ST.CHAR -> { prim(n, st(n)); box(st(n)) }
                st(n) == ST.STRING && n is NodePlus && (st(n.left) == ST.STRING || st(n.right) == ST.STRING) -> {
                    expr(n.left)
                    c.invokestatic(CD_String, "valueOf", MT_STR_OF)
                    expr(n.right)
                    c.invokestatic(CD_String, "valueOf", MT_STR_OF)
                    c.invokevirtual(CD_String, "concat", MT_STR_CONCAT)
                }
                else -> dynamicArith(n)
            }
        }

        // ---- プリミティブ ----

        private fun box(kind: ST) = c.boxPrim(kind)

        /** スタックの Object を、検査してプリミティブにする（直前に位置のノードを積んでおく）*/
        private fun unboxTo(kind: ST) = c.unboxChecked(kind)

        private fun loadPrim(kind: ST, slot: Int) { c.loadLocal(kind.tk, slot) }
        private fun storePrim(kind: ST, slot: Int) { c.storeLocal(kind.tk, slot) }

        /** 式の値をプリミティブで積む。型の分かる式は直接、それ以外は boxed() で Object を積んで検査・変換する */
        private fun primValue(n: INode, kind: ST, boxed: () -> Unit) {
            if (st(n).widensTo(kind)) primAs(n, kind) // Int は double に広げる、など
            else { boxed(); k(n); unboxTo(kind) }
        }

        /** 型の分かっている式を計算し、kind に変換して積む */
        private fun primAs(n: INode, kind: ST) {
            val s = st(n)
            prim(n, s)
            c.convertPrim(s, kind)
        }

        private fun primInt(n: INode) = prim(n, ST.INT)

        /** toInt などの組み込みの変換なら、その名前。引数の型も分かっていること */
        private fun conversion(n: INode): NodeCall? {
            if (n !is NodeCall || n in res.interp || n.args.size != 1) return null
            val t = n.target as? NodeVar ?: return null
            if (t.typeArgs != null || t.name !in CONVERSIONS || t.name !in builtins) return null
            return n.takeIf { st(it.args[0]).let { a -> a.num || (a == ST.CHAR && t.name != "round") } }
        }

        /** 静的な型が kind と分かっている式を、プリミティブのまま積む */
        private fun prim(n: INode, kind: ST) {
            primVar(n)?.takeIf { it.second == kind }?.let { (v, _) -> loadPrim(kind, ctx.local[v]!!); return }
            conversion(n)?.takeIf { CONVERSIONS[(it.target as NodeVar).name] == kind }?.let { call ->
                val a = call.args[0]
                if ((call.target as NodeVar).name == "round") {
                    if (st(a).rank <= 1) primAs(a, ST.INT)
                    else { primAs(a, ST.DOUBLE); call("roundDouble", mt(CD_int, CD_double)) }
                } else primAs(a, kind)
                return
            }
            when {
                n is NodeConst && ST.entries.any { it == kind && stOf(n) == kind } ->
                    if (kind == ST.BOOL) { if (n.value == true) c.iconst_1() else c.iconst_0() } else c.loadConstant(cv(n.value))
                n is NodeLogic -> logic(n)
                n is AbsNodeBinaryOp && isCompare(n) -> condInt(n)
                n is AbsNodeBinaryOp && arithmetic(n, kind) -> {}
                types.javaCalls[n]?.let { (it.exec as? Method)?.returnType == kind.clazz && !JavaArgs.throwing(it.exec) } == true -> emitJavaCall(types.javaCalls[n]!!, n, kind)
                directReturns(n, kind) -> emitDirectPrim(n, kind) // 再帰の fact など
                types.javaFields[n]?.field?.type == kind.clazz && kind.clazz != null -> emitField(types.javaFields[n]!!, kind) // Int.MAX_VALUE など
                recordFieldIs(n, kind.desc) -> emitRecordField(n as NodeDollar, types.recordFields[n]!!, kind)
                n is AbsNodeBinaryOp -> { dynamicArith(n); k(n); unboxTo(kind) }
                else -> { expr(n); k(n); unboxTo(kind) } // 呼び出しの結果など
            }
        }

        /** 両辺の型が分かっている四則演算と % を、JVM の命令で計算する。できなければ何も積まずに false */
        private fun arithmetic(n: AbsNodeBinaryOp, kind: ST): Boolean {
            val a = st(n.left)
            val b = st(n.right)
            if (n !is NodePlus && n !is NodeMinus && n !is NodeTimes && n !is NodeDiv && n !is NodeMod) return false
            if (a == ST.CHAR || b == ST.CHAR) {
                // Char ± 数 = Char、Char - Char = Int
                val ok = (n is NodePlus && a != b && (a.rank == 0 || b.rank == 0) && kind == ST.CHAR) ||
                    (n is NodeMinus && a == ST.CHAR && ((b == ST.CHAR && kind == ST.INT) || (b.rank == 0 && kind == ST.CHAR)))
                if (!ok) return false
                primAs(n.left, ST.INT); primAs(n.right, ST.INT)
                if (n is NodePlus) c.iadd() else c.isub()
                if (kind == ST.CHAR) c.i2c()
                return true
            }
            if (!a.num || !b.num || ST.promote(a, b) != kind) return false
            primAs(n.left, kind)
            primAs(n.right, kind)
            when (kind) {
                ST.INT -> when (n) {
                    is NodePlus -> c.iadd()
                    is NodeMinus -> c.isub()
                    is NodeTimes -> c.imul()
                    is NodeDiv -> { k(n); call("idiv", MT_IDIV) } // 0 除算を位置つきに
                    else -> { k(n); call("imod", MT_IDIV) }
                }
                ST.LONG -> when (n) {
                    is NodePlus -> c.ladd()
                    is NodeMinus -> c.lsub()
                    is NodeTimes -> c.lmul()
                    is NodeDiv -> { k(n); call("ldiv", MT_LDIV) }
                    else -> { k(n); call("lmod", MT_LDIV) }
                }
                ST.FLOAT -> when (n) {
                    is NodePlus -> c.fadd()
                    is NodeMinus -> c.fsub()
                    is NodeTimes -> c.fmul()
                    is NodeDiv -> c.fdiv()
                    else -> c.frem()
                }
                else -> when (n) {
                    is NodePlus -> c.dadd()
                    is NodeMinus -> c.dsub()
                    is NodeTimes -> c.dmul()
                    is NodeDiv -> c.ddiv()
                    else -> c.drem()
                }
            }
            return true
        }

        /** a && b / a || b を、1 / 0 の int で積む（左辺で決まれば右辺は計算しない）*/
        private fun logic(n: NodeLogic) {
            val end = c.newLabel()
            val short = c.newLabel()
            fun side(x: INode, left: Boolean) {
                if (st(x) == ST.BOOL) prim(x, ST.BOOL)
                else { expr(x); k(n); if (left) c.iconst_1() else c.iconst_0(); call("logicArg", mt(CD_boolean, O, O, CD_boolean)) }
            }
            side(n.left, true)
            if (n.isAnd) c.ifeq(short) else c.ifne(short)
            side(n.right, false)
            c.goto_(end)
            c.labelBinding(short)
            if (n.isAnd) c.iconst_0() else c.iconst_1()
            c.labelBinding(end)
        }

        /** 型が分からない四則演算: 両方 Int ならその場で、左が String なら連結、それ以外はノードに任せる */
        private fun dynamicArith(n: AbsNodeBinaryOp) {
            if (n !is NodePlus && n !is NodeMinus && n !is NodeTimes && n !is NodeDiv) {
                // % や # など: ノードの規則で計算する
                expr(n.left); expr(n.right); rt(); k(n); call("binop", MT_BINOP)
                return
            }
            val l = c.allocateLocal(TypeKind.REFERENCE)
            val r = c.allocateLocal(TypeKind.REFERENCE)
            expr(n.left); c.astore(l)
            expr(n.right); c.astore(r)
            val slow = c.newLabel()
            val end = c.newLabel()

            c.aload(l); c.instanceOf(CD_Integer); c.ifeq(slow)
            c.aload(r); c.instanceOf(CD_Integer); c.ifeq(slow)
            c.aload(l); unboxInt()
            c.aload(r); unboxInt()
            when (n) {
                is NodePlus -> c.iadd()
                is NodeMinus -> c.isub()
                is NodeTimes -> c.imul()
                is NodeDiv -> { k(n); call("idiv", MT_IDIV) }
                else -> error("四則演算ではありません")
            }
            boxInt()
            c.checkcast(CD_Object)
            c.goto_(end)

            c.labelBinding(slow)
            if (n is NodePlus) {
                val slow2 = c.newLabel()
                c.aload(l); c.instanceOf(CD_String); c.ifeq(slow2)
                c.aload(r); c.instanceOf(cd(ISeq::class.java)); c.ifne(slow2) // "a" + Seq は先頭に追加
                c.aload(l); c.checkcast(CD_String)
                c.aload(r); c.invokestatic(CD_String, "valueOf", MT_STR_OF)
                c.invokevirtual(CD_String, "concat", MT_STR_CONCAT)
                c.checkcast(CD_Object)
                c.goto_(end)
                c.labelBinding(slow2)
            }
            c.aload(l); c.aload(r); rt(); k(n); call("binop", MT_BINOP)
            c.labelBinding(end)
        }

        /** 比較を計算して、真なら 1、偽なら 0 の int を積む */
        private fun condInt(n: AbsNodeBinaryOp) {
            val a = st(n.left)
            val b = st(n.right)
            when {
                a == ST.CHAR && b == ST.CHAR -> { prim(n.left, a); prim(n.right, b); icmp(n) }
                a.num && b.num -> {
                    val t = ST.promote(a, b)
                    primAs(n.left, t); primAs(n.right, t)
                    val eq = n is NodeEq || n is NodeNeq
                    when (t) {
                        ST.INT -> icmp(n)
                        ST.LONG -> { c.lcmp(); zeroCmp(n) }
                        // == は IEEE の比較（NaN は等しくない）、大小は compareTo と同じ
                        ST.FLOAT -> { if (eq) c.fcmpl() else c.invokestatic(t.boxDesc, "compare", mt(CD_int, t.desc, t.desc)); zeroCmp(n) }
                        else -> { if (eq) c.dcmpl() else c.invokestatic(CD_Double, "compare", MT_DOUBLE_COMPARE); zeroCmp(n) }
                    }
                }
                else -> {
                    val l = c.allocateLocal(TypeKind.REFERENCE)
                    val r = c.allocateLocal(TypeKind.REFERENCE)
                    expr(n.left); c.astore(l)
                    expr(n.right); c.astore(r)
                    val slow = c.newLabel()
                    val end = c.newLabel()
                    c.aload(l); c.instanceOf(CD_Integer); c.ifeq(slow)
                    c.aload(r); c.instanceOf(CD_Integer); c.ifeq(slow)
                    c.aload(l); unboxInt()
                    c.aload(r); unboxInt()
                    icmp(n)
                    c.goto_(end)
                    c.labelBinding(slow)
                    c.aload(l); c.aload(r); rt(); k(n); call("binop", MT_BINOP)
                    c.checkcast(CD_Boolean)
                    c.invokevirtual(CD_Boolean, "booleanValue", MT_BOOL_VALUE)
                    c.labelBinding(end)
                }
            }
        }

        // スタックの int 2つを比べて 1 / 0 にする
        private fun icmp(n: INode) {
            val t = c.newLabel()
            val end = c.newLabel()
            when (n) {
                is NodeLt -> c.if_icmplt(t)
                is NodeGt -> c.if_icmpgt(t)
                is NodeLe -> c.if_icmple(t)
                is NodeGe -> c.if_icmpge(t)
                is NodeEq -> c.if_icmpeq(t)
                is NodeNeq -> c.if_icmpne(t)
                else -> error("比較ではありません")
            }
            c.iconst_0(); c.goto_(end)
            c.labelBinding(t); c.iconst_1()
            c.labelBinding(end)
        }

        // スタックの int（比較結果）と 0 を比べて 1 / 0 にする
        private fun zeroCmp(n: INode) {
            val t = c.newLabel()
            val end = c.newLabel()
            when (n) {
                is NodeLt -> c.iflt(t)
                is NodeGt -> c.ifgt(t)
                is NodeLe -> c.ifle(t)
                is NodeGe -> c.ifge(t)
                is NodeEq -> c.ifeq(t)
                is NodeNeq -> c.ifne(t)
                else -> error("比較ではありません")
            }
            c.iconst_0(); c.goto_(end)
            c.labelBinding(t); c.iconst_1()
            c.labelBinding(end)
        }

        /** if の条件を int（1 / 0）で積む。比較ならボックス化せずに直接分岐する */
        private fun ifCond(cond: INode, hasElse: Boolean, ifNode: INode) {
            when {
                cond is NodeConst && cond.value is Boolean -> if (cond.value == true) c.iconst_1() else c.iconst_0()
                cond is AbsNodeBinaryOp && isCompare(cond) -> condInt(cond)
                st(cond) == ST.BOOL -> prim(cond, ST.BOOL) // Bool の変数など: Boolean を作らずに分岐する
                else -> {
                    expr(cond)
                    if (hasElse) c.iconst_1() else c.iconst_0()
                    k(ifNode)
                    call("ifTest", MT_IF_TEST)
                }
            }
        }

        /** Int のはずの式を int で積む（irange の引数用） */
        private fun intArg(n: INode, posNode: INode) {
            if (st(n) == ST.INT) { primInt(n); return }
            expr(n)
            k(posNode)
            call("toInt", MT_TO_INT)
        }

        // ---- 1回だけ実行される領域の let（ランタイムの表 cakeGlobals）----

        /** 表の index 番を積む。まだ入っていなければ（宣言の前・namespace の初期化前）fallback で普通に引く */
        private fun emitGlobal(index: Int, fallback: () -> Unit) {
            rt(); c.getfield(CD_RUNTIME, "cakeGlobals", CD_OBJ_ARRAY); c.loadConstant(cv(index)); c.aaload()
            val ok = c.newLabel()
            c.dup()
            c.ifnonnull(ok)
            c.pop()
            fallback()
            c.labelBinding(ok)
        }

        /** 子をスロットに入れてノードを評価する、普通の経路 */
        private fun slotPath(n: INode) {
            val cs = CakeLinker.slotChildren(n)!!
            cs.forEach { expr(it) }
            rt(); cur(); a(n)
            if (cs.size == 1) call("slot1In", MT_SLOT1_IN) else call("slot2In", MT_SLOT2_IN)
        }

        // ---- obj$field と obj$m ----

        private fun recordFieldIs(n: INode, t: ClassDesc): Boolean {
            val rf = types.recordFields[n] ?: return false
            if (t == CD_Object) return false
            return types.slotOf(rf).desc == t
        }

        /** レコードの生成クラスのフィールドを getfield で読む。want がそのプリミティブなら箱に入れない */
        private fun emitRecordField(n: NodeDollar, rf: RecordField, want: ST?) {
            val cls = recordClassFor(rf.record) ?: error("レコードのクラスがありません")
            val slot = types.slotOf(rf)
            val t = slot.desc
            expr(n.target!!)
            c.checkcast(cls)
            c.getfield(cls, slot.jvm, t)
            ST.ofDesc(t)?.let { if (want != it) box(it) }
        }

        /** obj$m の m が、番号で読める namespace のメンバーなら、その変数 */
        private fun dollarGlobal(n: NodeDollar): Pair<DollarMember, VarInfo>? {
            val dm = types.dollarMembers[n] ?: return null
            val v = res.declVar[dm.decl] ?: return null
            return if (v.storage == Storage.GLOBAL) dm to v else null
        }

        /** obj$m を、メンバーを探さずに: m を表から読み、obj を渡す（self が最後なら残りの引数を待つ関数）*/
        private fun emitDollarMember(n: NodeDollar, g: Pair<DollarMember, VarInfo>) {
            val (dm, v) = g
            val fallback = c.newLabel()
            val end = c.newLabel()
            rt(); c.getfield(CD_RUNTIME, "cakeGlobals", CD_OBJ_ARRAY); c.loadConstant(cv(v.globalIndex)); c.aaload()
            c.dup()
            c.ifnull(fallback)
            expr(n.target!!)
            c.loadConstant(cv(dm.selfChain))
            k(n)
            call("dollarApply", MT_DOLLAR_APPLY)
            c.goto_(end)
            c.labelBinding(fallback)
            c.pop()
            slotPath(n) // namespace がまだ初期化されていない: 普通に引く（ここで初期化される）
            c.labelBinding(end)
        }

        // ---- static フィールドと enum の定数 ----

        /** getstatic で読む。want がそのプリミティブなら箱に入れない（null は Unit）*/
        private fun emitField(jf: JavaField, want: ST?) {
            val f = jf.field
            c.getstatic(jdesc(jf.owner), f.name, jdesc(f.type))
            convertReturn(f.type, want)
        }

        // ---- メソッド参照（値として取り出した Java のメソッド）----

        private fun refNodeOf(ref: JavaRef): INode =
            types.javaRefs.entries.first { it.value === ref }.key

        /** T.m / obj$m を関数の値にする */
        private fun emitRefValue(n: INode, ref: JavaRef) {
            val cls = ClassDesc.of(refClassName(prefix, idx(n)))
            when (ref.form) {
                RefForm.STATIC, RefForm.RECEIVER_LAST ->
                    if (isDirect(ref)) indyDirect(c, ref) else indyStage(c, cls, 0)
                RefForm.BOUND -> {
                    expr(ref.receiver!!) // レシーバを捕まえる
                    indyStage(c, cls, 1)
                }
            }
        }

        /** 引数が足りない適用: 受け取った引数を捕まえた途中の段の関数を、その場で作る */
        private fun emitPartial(n: NodeCall, jp: JavaPartial) {
            val ref = jp.ref
            val cls = ClassDesc.of(refClassName(prefix, idx(refNodeOf(ref))))
            when (ref.form) {
                RefForm.STATIC, RefForm.RECEIVER_LAST -> {
                    jp.args.forEach { expr(it) }
                    indyStage(c, cls, jp.args.size)
                }
                RefForm.BOUND -> {
                    // 引数を先に、レシーバを後に計算する（インタプリタと同じ順）
                    val temps = jp.args.map { a ->
                        expr(a)
                        val slot = c.allocateLocal(TypeKind.REFERENCE)
                        c.astore(slot)
                        slot
                    }
                    expr(ref.receiver!!)
                    temps.forEach { c.aload(it) }
                    indyStage(c, cls, 1 + jp.args.size)
                }
            }
        }

        // ---- Java の呼び出し（静的に決まったもの）----

        /** 引数を Java の引数の型にして積む */
        private fun argTo(n: INode, t: Class<*>) {
            val k = ST.ofClass(t)
            when {
                k != null && st(n).widensTo(k) -> primAs(n, k)
                k == ST.FLOAT && st(n) == ST.DOUBLE -> primAs(n, k)
                else -> { expr(n); c.toJavaParam(t) { k(n) } }
            }
        }

        private fun kindOf(t: Class<*>): TypeKind = ST.ofClass(t)?.tk ?: TypeKind.REFERENCE

        /** 戻り値を Cake の値（または want のプリミティブのまま）にする */
        private fun convertReturn(t: Class<*>, want: ST?) {
            val k = ST.ofClass(t)
            when {
                t == Void.TYPE -> unitValue()
                k != null -> if (want != k) box(k)
                else -> call("nonNull", MT_NON_NULL) // null は Unit
            }
        }

        /** 呼び出しの例外を、位置つきの Cake のエラーにする */
        private fun tryInvoke(node: INode, constructorOf: String? = null, invoke: (CodeBuilder) -> Unit) {
            val i = idx(node)
            c.trying({ b -> invoke(b) }, { cb ->
                cb.catching(ClassDesc.of("java.lang.Exception")) { h ->
                    h.aload(kSlot); h.loadConstant(cv(i)); h.aaload()
                    if (constructorOf == null) h.invokestatic(CD_RT, "nativeError", MT_NATIVE_ERROR)
                    else {
                        h.loadConstant(cv(constructorOf))
                        h.invokestatic(CD_RT, "constructorError", mt(CD_RTEX, ClassDesc.of("java.lang.Throwable"), O, CD_String))
                    }
                    h.athrow()
                }
            })
        }

        /** want がそのプリミティブなら、戻り値を箱に入れずに積む */
        private fun emitJavaCall(jc: JavaCall, node: INode, want: ST?) {
            // throws が付いていれば、値か例外を Result に包む
            val throwing = JavaArgs.throwing(jc.exec)
            fun tryCall() = c.invokestatic(ClassDesc.of(tryClassName(prefix, idx(node))), "call", tryCallType(jc, prefix, p))
            when (val e = jc.exec) {
                is Constructor<*> -> {
                    val owner = jdesc(e.declaringClass)
                    val ps = e.parameterTypes
                    if (ps.isEmpty()) jc.args.forEach { expr(it); c.pop() } // ダミーの値（副作用だけ）
                    if (throwing) {
                        if (ps.isNotEmpty()) jc.args.forEachIndexed { i, a -> argTo(a, ps[i]) }
                        tryCall()
                        return
                    }
                    c.new_(owner)
                    c.dup()
                    if (ps.isNotEmpty()) jc.args.forEachIndexed { i, a -> argTo(a, ps[i]) }
                    tryInvoke(node, e.declaringClass.name) { b -> b.invokespecial(owner, INIT_NAME, MethodTypeDesc.of(ConstantDescs.CD_void, *ps.map { jdesc(it) }.toTypedArray())) }
                }
                is Method -> {
                    val sup = jc.superOf // super$m: 親のメソッドをそのまま呼ぶメソッドが、レコードのクラスにある
                    val owner = e.declaringClass
                    val od = if (sup != null) recordClassFor(sup.node!!)!! else jdesc(owner)
                    val mname = if (sup != null) superBridgeName(sup.ancestors().count() - 1, e.name) else e.name
                    val ps = e.parameterTypes
                    val type = MethodTypeDesc.of(jdesc(e.returnType), *ps.map { jdesc(it) }.toTypedArray())
                    if (Modifier.isStatic(e.modifiers)) {
                        if (ps.isEmpty()) jc.args.forEach { expr(it); c.pop() }
                        else jc.args.forEachIndexed { i, a -> argTo(a, ps[i]) }
                        if (throwing) { tryCall(); return }
                        tryInvoke(node) { b -> b.invokestatic(od, e.name, type, owner.isInterface) }
                    } else {
                        // 引数を先に計算して一時変数へ、レシーバを後に（インタプリタと同じ順）
                        val temps = jc.args.mapIndexed { i, a ->
                            argTo(a, ps[i])
                            val kind = kindOf(ps[i])
                            val slot = c.allocateLocal(kind)
                            c.storeLocal(kind, slot)
                            kind to slot
                        }
                        expr(jc.receiver!!)
                        c.checkcast(od)
                        temps.forEach { (kind, slot) -> c.loadLocal(kind, slot) }
                        if (throwing) { tryCall(); return }
                        tryInvoke(node) { b ->
                            if (owner.isInterface && sup == null) b.invokeinterface(od, mname, type) else b.invokevirtual(od, mname, type)
                        }
                    }
                    convertReturn(e.returnType, want)
                }
            }
        }

        private fun block(children: List<INode>) {
            if (children.isEmpty()) { unitValue(); return }
            children.forEachIndexed { i, ch ->
                if (i < children.size - 1) ignoreValue(ch)
                expr(ch)
                if (i < children.size - 1) discard(ch)
            }
        }

        // ---- 呼び出し ----

        // ---- レコードのコピー ----

        private fun copyTypeOrNull(n: NodeCopy) { n.type?.let { expr(it) } ?: c.aconst_null() }

        private fun copyValues(n: NodeCopy) {
            c.loadConstant(cv(n.fields.size))
            c.anewarray(CD_Object)
            n.fields.forEachIndexed { j, (_, v) -> c.dup(); c.loadConstant(cv(j)); expr(v); c.aastore() }
        }

        /** r ~ [x: v, …]: 型が静的に決まっていれば、残りのフィールドを getfield で読んで、レコードのクラスを new する */
        private fun copyNode(n: NodeCall) {
            expr(n.args[0])
            copyFrom(n.target as NodeCopy, n)
        }

        /** スタックのレコードを、cp で変えたコピーに置き換える（n はエラーの位置）*/
        private fun copyFrom(cp: NodeCopy, n: NodeCall) {
            val rn = types.copyDefs[cp]?.node
            val cls = rn?.let { recordClassFor(it) }
            val r = c.allocateLocal(TypeKind.REFERENCE)
            c.astore(r)
            if (rn == null || cls == null || rn === BuiltinMaybe.valueNode || rn === BuiltinResult.valueNode || rn === BuiltinResult.errorNode) {
                c.aload(r); copyTypeOrNull(cp); copyValues(cp); k(cp); k(n)
                call("copy", mt(O, O, O, CD_OBJ_ARRAY, O, O))
                return
            }
            val ok = c.newLabel()
            c.aload(r); c.instanceOf(cls); c.ifne(ok)
            c.aload(r); c.loadConstant(cv(types.copyDefs[cp]!!.name)); k(n)
            call("copyError", mt(CD_RTEX, O, CD_String, O)); c.athrow()
            c.labelBinding(ok)
            val descs = rn.fields.map { RecordClassGen.jvmType(it.second) }
            val changed = HashMap<Int, Pair<TypeKind, Int>>()
            for ((name, v) in cp.fields) {
                val i = rn.fields.indexOfFirst { it.first == name }
                val kind = ST.ofDesc(descs[i])
                // look$bins: v … 元の look を読んで、そのコピーを作る
                fun nested() { c.aload(r); c.checkcast(cls); c.getfield(cls, "f$i", descs[i]); copyFrom((v as NodeNestedCopy).copy, n) }
                if (kind != null) primValue(v, kind) { expr(v) }
                else {
                    if (v is NodeNestedCopy) nested() else expr(v)
                    c.aload(r); c.loadConstant(cv(i)); k(n)
                    call("fieldValue", mt(O, O, O, CD_int, O)) // 型を検査する
                    if (descs[i] == CD_String) c.checkcast(CD_String)
                }
                val tk = kind?.tk ?: TypeKind.REFERENCE
                val slot = c.allocateLocal(tk)
                c.storeLocal(tk, slot)
                changed[i] = tk to slot
            }
            val cdType = cd(CakeTypeObject::class.java)
            c.new_(cls); c.dup()
            c.aload(r); c.checkcast(cls)
            c.invokevirtual(cls, "getType", mt(cdType))
            descs.forEachIndexed { i, d ->
                changed[i]?.let { (tk, slot) -> c.loadLocal(tk, slot) }
                    ?: run { c.aload(r); c.checkcast(cls); c.getfield(cls, "f$i", d) }
            }
            c.invokespecial(cls, INIT_NAME, MethodTypeDesc.of(CD_void, *(listOf(cdType) + descs).toTypedArray()))
        }

        /** xs$map など、Seq の関数。引数を先に、xs を後に計算して、SeqOps のメソッドを直接呼ぶ */
        private fun seqCall(n: INode, t: NodeDollar, args: List<INode>) {
            val temps = args.map { a -> expr(a); c.allocateLocal(TypeKind.REFERENCE).also { c.astore(it) } }
            expr(t.target!!)
            val self = c.allocateLocal(TypeKind.REFERENCE)
            c.astore(self)
            // Cake のレコードなら、自分で実装した map などがあるかもしれないので、名前で引く
            val slow = c.newLabel()
            val end = c.newLabel()
            c.aload(self); c.instanceOf(cd(CakeRecordSeq::class.java)); c.ifne(slow)
            catchCall(idx(n)) { b ->
                temps.forEach { b.aload(it) }
                b.aload(self)
                b.invokestatic(cd(SeqOps::class.java), t.name, mt(O, *Array(args.size + 1) { O }))
            }
            c.goto_(end)
            c.labelBinding(slow)
            c.loadConstant(cv(args.size)); c.anewarray(CD_Object)
            temps.forEachIndexed { j, s -> c.dup(); c.loadConstant(cv(j)); c.aload(s); c.aastore() }
            c.aload(self); rt(); cur(); k(t); k(n)
            call("seqDollar", mt(O, CD_OBJ_ARRAY, O, R, S, O, O))
            c.labelBinding(end)
        }

        private fun callNode(n: NodeCall) {
            if (n.target is NodeCopy && n.args.size == 1) { copyNode(n); return }
            if (n in res.overloadCall) { overloadCallNode(n); return }
            (n.target as? NodeDollar)?.let { t -> types.traitCalls[t]?.takeIf { it.selfChain - 1 == n.args.size } }
                ?.let { tc -> traitCallNode(n, n.target, tc); return }
            if (n.args.any { it is NodeVar && it.isUnderscore() }) { partialNode(n); return }
            if (inlineIf(n) || inlineFor(n) || inlineLoop(n)) return
            // 静的に決まった Java のメソッド・コンストラクタは、直接 invoke する
            types.javaCalls[n]?.let { emitJavaCall(it, n, null); return }
            types.javaPartials[n]?.let { emitPartial(n, it); return }
            // (a, b) ~ obj$m（m は namespace のメンバー）: メンバーを番号で読み、m(a)(b)(obj) を直接呼ぶ
            val t = n.target
            if (t is NodeDollar) {
                types.seqMembers[t]?.let { m -> if (SeqOps.table[m]!!.arity == n.args.size + 1) { seqCall(n, t, n.args); return } }
                val dm = types.dollarMembers[t]
                val v = dm?.let { res.declVar[it.decl] }
                if (dm != null && v != null && v.storage == Storage.GLOBAL && n.args.size == dm.selfChain - 1) {
                    emitSelfCall(n, t, v)
                    return
                }
            }
            if (n.args.size == 1 && isBuiltinCall(n.target, "seq")) {
                expr(n.args[0]); call("seqOfOne", mt(O, O))
                return
            }
            // let で定義した関数に引数が揃った呼び出し: static メソッド d を直接呼ぶ
            val dc = directCall(n)
            if (n in tailNodes) {
                if (dc != null && selfLoop === dc.first) { emitDirect(n, dc.first, n.args, dc.second, null); return }
                if (tailObjOk) { callGeneric(n, tail = true); return }
            }
            dc?.let { (info, load) -> emitDirect(n, info, n.args, load, null); return }
            callGeneric(n)
        }

        /**
         * v ~ match { パターン => 式 … }
         *   v を JVM の変数に置き、枝ごとにパターンを順に試す。合わなければ次の枝へ。
         *   受け取る名前はその枝の変数（LOCAL か CELL）。
         */
        private fun matchNode(n: NodeCall) {
            val m = n.target as NodeMatch
            val vars = res.matchVars[n]!!
            expr(n.args[0])
            val scrut = c.allocateLocal(TypeKind.REFERENCE)
            c.astore(scrut)
            if (m !in types.matchChecked) { c.aload(scrut); k(n); call("matchCheck", mt(CD_void, O, O)) }
            val end = c.newLabel()
            m.arms.forEachIndexed { i, (p, body, guard) ->
                val next = c.newLabel()
                val mv = vars[i].vars
                val savedCur = ctx.curSlot
                if (vars[i].info.needsFrame) {
                    // 名前で引かれる変数がある枝だけ、スコープを1段積む
                    cur(); call("childScope", MT_CHILD_SCOPE)
                    ctx.curSlot = c.allocateLocal(TypeKind.REFERENCE).also { c.astore(it) }
                }
                for (v in mv.values) {
                    when (v.storage) {
                        Storage.CELL -> {
                            c.aconst_null(); call("newCell", MT_NEW_CELL)
                            val slot = c.allocateLocal(TypeKind.REFERENCE)
                            c.astore(slot)
                            ctx.local[v] = slot
                        }
                        Storage.SCOPE -> {}
                        else -> ctx.local[v] = c.allocateLocal(TypeKind.REFERENCE)
                    }
                }
                patternTest(p, { c.aload(scrut) }, next, mv, n)
                guard?.let { g ->
                    if (g is AbsNodeBinaryOp && isCompare(g)) condInt(g)
                    else if (st(g) == ST.BOOL) prim(g, ST.BOOL)
                    else { expr(g); k(g); call("guard", mt(CD_boolean, O, O)) }
                    c.ifeq(next)
                }
                expr(body)
                ctx.curSlot = savedCur
                c.checkcast(CD_Object) // 枝ごとに違う生成クラスの値でも、合流点では Object
                c.goto_(end)
                c.labelBinding(next)
            }
            c.aload(scrut); k(n); call("matchFail", mt(ClassDesc.of("java.lang.Throwable"), O, O)); c.athrow()
            c.labelBinding(end)
        }

        /** パターンの定数を積む */
        private fun literal(x: Any) {
            when (x) {
                is Int -> { c.loadConstant(cv(x)); c.invokestatic(CD_Integer, "valueOf", mt(CD_Integer, CD_int)) }
                is Double -> { c.loadConstant(cv(x)); c.invokestatic(CD_Double, "valueOf", mt(CD_Double, CD_double)) }
                is String -> c.loadConstant(cv(x))
                is Boolean -> c.getstatic(CD_Boolean, if (x) "TRUE" else "FALSE", CD_Boolean)
                is Long -> { c.loadConstant(cv(x)); c.boxPrim(ST.LONG) }
                is Float -> { c.loadConstant(cv(x)); c.boxPrim(ST.FLOAT) }
                else -> c.getstatic(ClassDesc.of("kotlin.Unit"), "INSTANCE", ClassDesc.of("kotlin.Unit"))
            }
        }

        /** load で積んだ値がパターン p に合わなければ fail へ飛ぶ。合えば受け取る名前に値を入れる */
        private fun patternTest(p: Pattern, load: () -> Unit, fail: java.lang.classfile.Label, mv: Map<String, VarInfo>, n: NodeCall) {
            when (p) {
                Pattern.Wild -> {}
                is Pattern.Bind -> {
                    val v = mv[p.name]!!
                    if (v.storage == Storage.SCOPE) {
                        cur(); c.loadConstant(cv(p.name)); load(); call("declareIn", MT_DECLARE_IN); c.pop()
                        return
                    }
                    load()
                    if (v.storage == Storage.CELL) { c.aload(ctx.local[v]!!); call("cellPut", mt(CD_void, O, O)) }
                    else c.astore(ctx.local[v]!!)
                }
                is Pattern.Lit -> {
                    load()
                    literal(p.value)
                    call("litEq", mt(CD_boolean, O, O))
                    c.ifeq(fail)
                }
                is Pattern.Matrix -> {
                    val size = if (p.size) 1 else 0
                    load(); expr(p.type)
                    c.loadConstant(cv(if (p.size) -1 else p.rows)); c.loadConstant(cv(if (p.size) -1 else p.cols))
                    call("isMatrix", mt(CD_boolean, O, O, CD_int, CD_int))
                    c.ifeq(fail)
                    for ((i, j) in p.same) {
                        load(); c.loadConstant(cv(size)); c.loadConstant(cv(i)); c.loadConstant(cv(j))
                        call("matrixSame", mt(CD_boolean, O, CD_boolean, CD_int, CD_int))
                        c.ifeq(fail)
                    }
                    p.subs.forEachIndexed { i, sp ->
                        if (sp != Pattern.Wild) patternTest(sp, {
                            load(); c.loadConstant(cv(size)); c.loadConstant(cv(i))
                            call("matrixSlot", mt(O, O, CD_boolean, CD_int))
                        }, fail, mv, n)
                    }
                }
                is Pattern.Seq -> {
                    val size = p.subs.size
                    load()
                    c.loadConstant(cv(if (p.rest < 0) size else p.rest)); c.loadConstant(cv(if (p.rest < 0) 0 else size - p.rest)); c.loadConstant(cv(if (p.rest < 0) 0 else 1))
                    call("seqParts", mt(CD_OBJ_ARRAY, O, CD_int, CD_int, CD_boolean))
                    val at = storeArray(fail)
                    if (p.rest >= 0) patternTest(Pattern.Bind(p.restName!!), { c.aload(at); c.loadConstant(cv(size)); c.aaload() }, fail, mv, n)
                    parts(p.subs, at, fail, mv, n)
                }
                is Pattern.Dict -> {
                    load(); expr(p.type); call("isRecord", mt(CD_boolean, O, O))
                    c.ifeq(fail)
                    p.subs.forEachIndexed { i, sp ->
                        load(); literal(p.keys[i]); call("dictGet", mt(O, O, O))
                        val x = c.allocateLocal(TypeKind.REFERENCE)
                        c.astore(x); c.aload(x)
                        c.ifnull(fail)
                        patternTest(sp, { c.aload(x) }, fail, mv, n)
                    }
                }
                is Pattern.Variant -> {
                    val rd = types.patternVariants[p]
                    val rn = rd?.node
                    val rcls = rn?.let { recordClassFor(it) }
                    if (rn != null && rcls != null) {
                        // バリアントかレコード型が静的に決まっている: instanceof とフィールドの getfield
                        load()
                        c.instanceOf(rcls)
                        c.ifeq(fail)
                        p.subs?.forEachIndexed { i, sp ->
                            if (sp == Pattern.Wild) return@forEachIndexed
                            val k = p.fields?.get(i)?.let { f -> rd.fields.indexOfFirst { it.first == f } } ?: i
                            val (jvm, t) = if (p.byType) types.slotOf(RecordField(rn, k)).let { it.jvm to it.desc } else "f$k" to RecordClassGen.jvmType(rn.fields[k].second)
                            patternTest(sp, {
                                load(); c.checkcast(rcls); c.getfield(rcls, jvm, t)
                                ST.ofDesc(t)?.let { box(it) }
                            }, fail, mv, n)
                        }
                        return
                    }
                    load()
                    if (p.prefix != null && !p.byType) expr(p.prefix) else c.aconst_null()
                    if (p.byType) expr(p.type) else c.aconst_null()
                    c.loadConstant(cv(p.name))
                    c.loadConstant(cv(p.subs?.size ?: -1))
                    if (p.fields != null) c.loadConstant(cv(p.fields.joinToString(","))) else c.aconst_null()
                    k(n)
                    call("patternFields", mt(CD_OBJ_ARRAY, O, O, O, CD_String, CD_int, CD_String, O))
                    parts(p.subs.orEmpty(), storeArray(fail), fail, mv, n)
                }
            }
        }

        /** 積んである配列を変数に置く。null なら fail へ飛ぶ */
        private fun storeArray(fail: java.lang.classfile.Label): Int {
            val at = c.allocateLocal(TypeKind.REFERENCE)
            c.astore(at); c.aload(at)
            c.ifnull(fail)
            return at
        }

        /** 配列 at の要素を、順に subs に当てる */
        private fun parts(subs: List<Pattern>, at: Int, fail: java.lang.classfile.Label, mv: Map<String, VarInfo>, n: NodeCall) =
            subs.forEachIndexed { i, sp -> if (sp != Pattern.Wild) patternTest(sp, { c.aload(at); c.loadConstant(cv(i)); c.aaload() }, fail, mv, n) }

        /** (a, _, c) ~ f: 引数を先に（_ は null）、関数を後に計算して、残りを待つ関数を作る */
        private fun partialNode(n: NodeCall) {
            c.loadConstant(cv(n.args.size))
            c.anewarray(CD_Object)
            n.args.forEachIndexed { j, a ->
                if (a is NodeVar && a.isUnderscore()) return@forEachIndexed
                c.dup(); c.loadConstant(cv(j)); expr(a); c.aastore()
            }
            val arr = c.allocateLocal(TypeKind.REFERENCE)
            c.astore(arr)
            expr(n.target)
            c.aload(arr)
            k(n)
            call("partial", MT_PARTIAL)
        }

        // ---- 直接呼び出し ----

        /** 引数の静的な型がすべて分かっているか（Dyn を通る値は、引数の型の検査が要るので直接呼ばない）*/
        private fun argsKnown(args: List<INode>): Boolean = args.all { a ->
            val t = types.nodes[a]?.let { prune(it) }
            t != null && t !is TDyn && t !is TMeta
        }

        /** n が、let で定義した関数への引数の揃った呼び出しなら、その情報と関数の値の積み方 */
        private fun directCall(n: NodeCall): Pair<DirectInfo, () -> Unit>? {
            val target = n.target as? NodeVar ?: return null
            val v = res.varRef[target] ?: return null
            val d = types.declOf[v] ?: return null
            val info = types.directs[d.init as? NodeFunction ?: return null] ?: return null
            if (n.args.size != info.chain.size || !argsKnown(n.args)) return null
            val load: () -> Unit = when (v.storage) {
                Storage.GLOBAL -> { { emitGlobal(v.globalIndex) { cur(); k(target); call("getVarIn", MT_GETVAR_IN) } } }
                Storage.LOCAL -> { val slot = ctx.local[v] ?: return null; if (!ctx.fast) return null; { c.aload(slot) } }
                Storage.CELL -> { if (!ctx.fast) return null; { loadCapture(v); k(target); call("cellGet", MT_CELL_GET) } }
                else -> return null
            }
            return info to load
        }

        /** 引数を先に計算して一時変数へ、関数の値を後に（インタプリタと同じ順）。want がそのプリミティブなら箱に入れない */
        // ---- trait ----

        /** @Trait { … }: 本体の宣言は型の namespace に入れ、最後に検査・既定の実装の写し・記録をする */
        private fun implNode(n: NodeImpl) {
            if (ctx.fast) allocBlockVars(n.body)
            for (ch in n.body.children) { expr(ch); c.pop() }
            expr(n.trait)
            rt(); cur(); k(n); call("implementTrait", MT_IMPLEMENT_TRAIT)
        }

        /** trait の interface（このプログラムで定義した trait なら）*/
        private fun traitIface(tc: TraitCall): ClassDesc? =
            tc.def.node?.let { p.index[it] }?.let { ClassDesc.of(traitIfaceName(prefix, it, p)) }

        /** obj が interface を実装していれば invokeinterface。でなければ（Dyn から来た値など）名前で引く $ */
        private fun traitDispatch(obj: Int, iface: ClassDesc, tc: TraitCall, args: List<Int>, slow: () -> Unit) {
            val viaName = c.newLabel()
            val end = c.newLabel()
            c.aload(obj); c.instanceOf(iface); c.ifeq(viaName)
            c.aload(obj); c.checkcast(iface)
            args.forEach { c.aload(it) }
            c.invokeinterface(iface, traitMethodName(tc.name), MethodTypeDesc.of(CD_Object, *List(args.size) { CD_Object }.toTypedArray()))
            c.goto_(end)
            c.labelBinding(viaName)
            slow()
            c.labelBinding(end)
        }

        /** x$m（m が self だけを受け取る trait のメンバー）*/
        private fun traitDollar(n: NodeDollar, tc: TraitCall) {
            val iface = traitIface(tc) ?: run { expr(n.target!!); rt(); cur(); a(n); call("slot1In", MT_SLOT1_IN); return }
            expr(n.target!!)
            val obj = c.allocateLocal(TypeKind.REFERENCE)
            c.astore(obj)
            traitDispatch(obj, iface, tc, emptyList()) { c.aload(obj); rt(); cur(); a(n); call("slot1In", MT_SLOT1_IN) }
        }

        /** (a, b) ~ x$m（引数がそろった trait のメンバーの呼び出し）: 引数を先に、x を後に計算する */
        private fun traitCallNode(n: NodeCall, t: NodeDollar, tc: TraitCall) {
            val iface = traitIface(tc) ?: run { callGeneric(n); return }
            val temps = n.args.map { a ->
                expr(a)
                val slot = c.allocateLocal(TypeKind.REFERENCE)
                c.astore(slot)
                slot
            }
            expr(t.target!!)
            val obj = c.allocateLocal(TypeKind.REFERENCE)
            c.astore(obj)
            traitDispatch(obj, iface, tc, temps) {
                argArray(temps.map { Triple(ST.ANY, it, false) })
                c.aload(obj); rt(); cur(); a(t); call("slot1In", MT_SLOT1_IN) // x$m の値
                k(n); call("callN", MT_CALLN)
            }
        }

        // ---- オーバーロード ----

        /** let f<型…>: 値 … 値を計算し、型引数を付けて名前で宣言する。番号があれば表にも入れる */
        private fun overloadDecl(n: NodeVarDecl) {
            expr(n.init)
            rt(); cur(); k(n); call("declareOverload", MT_DECL_OVERLOAD)
            res.declVar[n]?.takeIf { it.storage == Storage.GLOBAL }?.let { g ->
                rt(); c.loadConstant(cv(g.globalIndex)); call("setGlobal", MT_SET_GLOBAL)
            }
        }

        /** 引数の一時変数から Object[] を作る（プリミティブは箱に入れる）*/
        private fun argArray(temps: List<Triple<ST, Int, Boolean>>) {
            c.loadConstant(cv(temps.size))
            c.anewarray(CD_Object)
            temps.forEachIndexed { j, (kind, slot, prim) ->
                c.dup(); c.loadConstant(cv(j))
                if (prim) { loadPrim(kind, slot); box(kind) } else c.aload(slot)
                c.aastore()
            }
        }

        /**
         * オーバーロードの呼び出し。
         *   型検査で候補が決まり、その候補に番号があれば: 表から読んで呼ぶ（let の関数なら d を直接）
         *   それ以外（候補が決まらない、まだ宣言されていない）: 実行時に引数の型で選ぶ
         */
        private fun overloadCallNode(n: NodeCall) {
            val decl = types.overloadTarget[n]
            val g = decl?.let { res.declVar[it] }?.takeIf { it.storage == Storage.GLOBAL }
            val byName: (List<Triple<ST, Int, Boolean>>) -> Unit = { temps ->
                rt(); cur(); argArray(temps); k(n); call("callOverloaded", MT_CALL_OVERLOADED)
            }
            val loadGlobal: () -> Unit = {
                rt(); c.getfield(CD_RUNTIME, "cakeGlobals", CD_OBJ_ARRAY); c.loadConstant(cv(g!!.globalIndex)); c.aaload()
            }
            val info = (decl?.init as? NodeFunction)?.let { types.directs[it] }
            if (g != null && info != null && n.args.size == info.chain.size && argsKnown(n.args)) {
                emitDirect(n, info, n.args, loadGlobal, null, byName)
                return
            }
            val temps = n.args.map { a ->
                expr(a)
                val slot = c.allocateLocal(TypeKind.REFERENCE)
                c.astore(slot)
                Triple(ST.ANY, slot, false)
            }
            if (g == null) { byName(temps); return }
            val viaName = c.newLabel()
            val end = c.newLabel()
            loadGlobal()
            c.dup(); c.ifnull(viaName)
            val f = c.allocateLocal(TypeKind.REFERENCE)
            c.astore(f)
            argArray(temps); c.aload(f); k(n); call("callN", MT_CALLN)
            c.goto_(end)
            c.labelBinding(viaName)
            c.pop()
            byName(temps)
            c.labelBinding(end)
        }

        private fun emitDirect(n: INode, info: DirectInfo, args: List<INode>, load: () -> Unit, want: ST?,
                               ifNull: ((List<Triple<ST, Int, Boolean>>) -> Unit)? = null) {
            val cls = ClassDesc.of(CakeLinker.unitName(prefix, idx(info.outer)))
            val temps = args.mapIndexed { i, a ->
                val kind = info.paramKinds[i]
                if (kind != null) {
                    primValue(a, kind) { expr(a) }
                    val slot = c.allocateLocal(kind.tk)
                    storePrim(kind, slot)
                    Triple(kind, slot, true)
                } else {
                    expr(a)
                    val slot = c.allocateLocal(TypeKind.REFERENCE)
                    c.astore(slot)
                    Triple(ST.ANY, slot, false)
                }
            }
            load()
            val fslot = c.allocateLocal(TypeKind.REFERENCE)
            c.astore(fslot)
            val i = idx(n)
            val slow = c.newLabel()
            val end = c.newLabel()
            // 自分への末尾呼び出し: 同じ関数の値なら、引数を入れ替えて先頭へ
            if (n in tailNodes && selfLoop === info && args.size == info.chain.size) {
                val other = c.newLabel()
                c.aload(fslot); c.aload(0); c.if_acmpne(other)
                info.chain.forEachIndexed { j, fn ->
                    val pv = res.paramVar[fn]!!
                    val (kind, slot, prim) = temps[j]
                    val dst = ctx.local[pv]!!
                    if (prim) { loadPrim(kind, slot); storePrim(kind, dst) } else { c.aload(slot); c.astore(dst) }
                }
                c.goto_(loopTop!!)
                c.labelBinding(other)
            }
            // 念のため: 値がその関数のクラスでなければ（解釈実行で作られた場合など）、普通に1段ずつ呼ぶ
            c.aload(fslot); c.instanceOf(cls); c.ifeq(slow)
            c.aload(fslot); c.checkcast(cls)
            temps.forEach { (kind, slot, prim) -> if (prim) loadPrim(kind, slot) else c.aload(slot) }
            catchCall(i) { it.invokestatic(cls, "d", info.desc(cls)) }
            if (info.retKind == null) call("trampoline", MT_TRAMPOLINE) // d が TailCall を返したとき
            val rk = info.retKind
            if (rk != null && want != rk) box(rk)
            c.goto_(end)
            c.labelBinding(slow)
            if (ifNull != null) {
                // 値がまだない（宣言の前）: ifNull で計算する
                val notNull = c.newLabel()
                c.aload(fslot); c.ifnonnull(notNull)
                ifNull(temps)
                if (rk != null && want == rk) { k(n); unboxTo(rk) }
                c.goto_(end)
                c.labelBinding(notNull)
            }
            c.aload(fslot)
            temps.forEachIndexed { j, (kind, slot, prim) ->
                k(n); c.loadConstant(cv(j)); call("fnOf", MT_FN_OF)
                if (prim) { loadPrim(kind, slot); box(kind) } else c.aload(slot)
                catchCall(i) { it.invokeinterface(CD_CAKEFN, "run", MT_SAM) }
            }
            if (rk != null && want == rk) { k(n); unboxTo(rk) }
            c.labelBinding(end)
        }

        /** 呼び出しを、例外を位置つきにする try で囲む */
        private fun catchCall(i: Int, invoke: (CodeBuilder) -> Unit) {
            c.trying({ b -> invoke(b) }, { cb ->
                cb.catching(ClassDesc.of("java.lang.Exception")) { h ->
                    h.aload(kSlot); h.loadConstant(cv(i)); h.aaload()
                    h.invokestatic(CD_RT, "callError", MT_CALL_ERROR)
                    h.athrow()
                }
            })
        }

        /** 戻り値が kind のプリミティブの直接呼び出しなら、箱に入れずに積む（primInt などから使う）*/
        private fun directReturns(n: INode, kind: ST): Boolean {
            if (n !is NodeCall) return false
            val (info, _) = directCall(n) ?: return false
            return info.retKind == kind
        }

        private fun emitDirectPrim(n: INode, kind: ST) {
            n as NodeCall
            val (info, load) = directCall(n)!!
            emitDirect(n, info, n.args, load, kind)
        }

        private fun emitSelfCall(n: NodeCall, t: NodeDollar, v: VarInfo) {
            val generic = c.newLabel()
            val end = c.newLabel()
            rt(); c.getfield(CD_RUNTIME, "cakeGlobals", CD_OBJ_ARRAY); c.loadConstant(cv(v.globalIndex)); c.aaload()
            c.dup()
            c.ifnull(generic) // namespace がまだ初期化されていない: 普通の呼び出しで初期化させる
            val f = c.allocateLocal(TypeKind.REFERENCE)
            c.astore(f)
            // メソッドが let { …, self | … } なら、m(a)(b)(obj) を d の直接呼び出しに
            val dm = types.dollarMembers[t]!!
            val info = (dm.decl.init as? NodeFunction)?.let { types.directs[it] }
            if (info != null && info.chain.size == n.args.size + 1 && argsKnown(n.args + t.target!!)) {
                emitDirect(n, info, n.args + t.target, { c.aload(f) }, null)
                c.goto_(end)
                c.labelBinding(generic)
                c.pop()
                callGeneric(n)
                c.labelBinding(end)
                return
            }
            // 引数を先に、レシーバを後に（インタプリタと同じ順）
            c.loadConstant(cv(n.args.size))
            c.anewarray(CD_Object)
            n.args.forEachIndexed { j, arg -> c.dup(); c.loadConstant(cv(j)); expr(arg); c.aastore() }
            val arr = c.allocateLocal(TypeKind.REFERENCE)
            c.astore(arr)
            expr(t.target!!)
            val obj = c.allocateLocal(TypeKind.REFERENCE)
            c.astore(obj)
            c.aload(f); c.aload(arr); c.aload(obj); k(n)
            call("applySelf", MT_APPLY_SELF)
            c.goto_(end)
            c.labelBinding(generic)
            c.pop()
            callGeneric(n)
            c.labelBinding(end)
        }

        /**
         * 一般の呼び出し: 引数を先に、呼ぶ関数を後に計算する（NodeCall と同じ順）。
         * 呼び出し箇所ごとに invokeinterface CakeFunction.run を出すので、JIT が箇所ごとにインライン化できる。
         */
        private fun callGeneric(n: NodeCall, tail: Boolean = false) {
            val temps = n.args.map { arg ->
                expr(arg)
                val slot = c.allocateLocal(TypeKind.REFERENCE)
                c.astore(slot)
                slot
            }
            // obj$m: Java のメソッドかもしれないなら、引数を受け取ってから選べる形で受け取る
            val t = n.target
            val late = t is NodeDollar && lateDollar(t)
            if (late) { expr((t as NodeDollar).target!!); rt(); cur(); k(t); call("dollarCallee", mt(O, O, R, S, O)) }
            else expr(t)
            val i = idx(n)
            val end = c.newLabel()
            if (late || temps.size > 1) {
                // Java のメソッド: 引数をまとめて渡し、その数で選ぶ
                val single = c.newLabel()
                c.dup(); c.instanceOf(CD_MULTIARG); c.ifeq(single)
                argArray(temps.map { Triple(ST.ANY, it, false) })
                k(n); call("applyMulti", mt(O, O, CD_OBJ_ARRAY, O))
                c.goto_(end)
                c.labelBinding(single)
            }
            temps.forEachIndexed { j, slot ->
                k(n); c.loadConstant(cv(j)); call("fnOf", MT_FN_OF) // 関数でなければ位置つきのエラー
                c.aload(slot)
                if (tail && j == temps.size - 1) call("tailCall", MT_TAILCALL) // 最後の適用: TailCall を返す
                else catchCall(i) { it.invokeinterface(CD_CAKEFN, "run", MT_SAM) }
            }
            c.labelBinding(end)
        }

        /** 静的に何か決まっていない obj$m か（名前で引くもの）*/
        private fun lateDollar(t: NodeDollar): Boolean = t !in res.interp && t.target != null &&
            types.javaCalls[t] == null && types.recordFields[t] == null && types.traitCalls[t]?.selfChain != 1 &&
            types.javaRefs[t] == null && dollarGlobal(t) == null

        private fun isBuiltinCall(t: INode, name: String) = CakeLinker.isBuiltinCall(t, name, builtins)

        /** { ... } の本体をその場に展開する。値を1つ積む */
        private fun inlineBlock(
            fn: NodeFunction, name: String, returnable: Boolean,
            primInt: (() -> Unit)? = null, value: () -> Unit,
        ) {
            if (!ctx.fast) {
                // 領域: 名前のスコープを1段積む
                rt()
                c.loadConstant(cv(name))
                value()
                if (returnable) c.iconst_1() else c.iconst_0()
                call("pushFrame", MT_PUSH)
                val saved = c.allocateLocal(TypeKind.REFERENCE)
                c.astore(saved)
                block(fn.block.children)
                rt()
                c.aload(saved)
                call("popFrame", MT_POP)
                return
            }
            // JVM の変数方式: 名前で引く変数があるときだけスコープを1段積む
            val info = res.inlined[fn] ?: error("インライン化の情報がありません")
            val saved = ctx.curSlot
            if (info.needsFrame) {
                cur(); call("childScope", MT_CHILD_SCOPE)
                val slot = c.allocateLocal(TypeKind.REFERENCE)
                c.astore(slot)
                ctx.curSlot = slot
            }
            bindParam(res.paramVar[fn]!!, name, fn, primInt, value)
            blockBody(fn.block)
            ctx.curSlot = saved
        }

        /** 値を使わない、else のない if（値を Maybe に包まない）*/
        private val ignored: MutableSet<INode> = java.util.Collections.newSetFromMap(IdentityHashMap())

        /** n の値を使わない: n が if なら、枝の最後の式の値も使わない */
        private fun ignoreValue(n: INode?) {
            if (n !is NodeCall || n in res.interp) return
            val s = CakeLinker.ifShape(n, builtins) ?: return
            ignored += n
            ignoreValue(s.thenFn.block.children.lastOrNull())
            ignoreValue(s.elseFn?.block?.children?.lastOrNull())
        }

        // cond ~ if { A }  /  cond ~ if { A } { B }
        private fun inlineIf(n: NodeCall): Boolean {
            val shape = CakeLinker.ifShape(n, builtins) ?: return false
            val thenFn = shape.thenFn
            val elseFn = shape.elseFn

            ifCond(shape.cond, elseFn != null, n)
            val elseL = c.newLabel()
            val end = c.newLabel()
            c.ifeq(elseL)
            inlineBlock(thenFn, "it", false) { unitValue() }
            if (elseFn == null && n !in ignored) boxMaybe("M")
            c.goto_(end)
            c.labelBinding(elseL)
            if (elseFn != null) inlineBlock(elseFn, "it", false) { unitValue() }
            else if (n in ignored) unitValue()
            else call("maybeNull", mt(O)) // else がなければ Maybe.Null
            c.labelBinding(end)
            return true
        }

        /** 定数として置ける（public で、配列でない）クラスか。調べるのはコンパイル時だけ */
        private fun constantClass(name: String): Boolean = !name.startsWith("[") && try {
            Modifier.isPublic(Class.forName(name, false, CakeRuntime::class.java.classLoader).modifiers)
        } catch (_: Throwable) {
            false
        }

        /**
         * l ? r: l が Maybe.Value ならその中身、Maybe.Null なら r。
         * cond ~ if { A } ? B は、cond が偽なら A を作らずに B へ進む（A が Maybe.Null を返したときも B）。
         */
        private fun questionNode(n: NodeQuestion) {
            val end = c.newLabel()
            val right = c.newLabel()
            val shape = (n.left as? NodeCall)?.takeIf { it !in res.interp }
                ?.let { CakeLinker.ifShape(it, builtins) }?.takeIf { it.elseFn == null }
            if (shape != null) {
                ifCond(shape.cond, false, n.left)
                c.ifeq(right)
                inlineBlock(shape.thenFn, "it", false) { unitValue() }
            } else {
                expr(n.left)
            }
            // Maybe.Value なら value を取り出す
            val notValue = c.newLabel()
            val cdValue = ClassDesc.of(MaybeValue::class.java.name)
            c.dup(); c.instanceOf(cdValue); c.ifeq(notValue)
            c.checkcast(cdValue); c.getfield(cdValue, "f0", CD_Object)
            c.goto_(end)
            c.labelBinding(notValue)
            // Maybe.Null なら右辺。Result と、trait Box を実装した型も同じ（Boxes.unwrap は、値がなければ null）
            catchCall(idx(n)) { it.invokestatic(ClassDesc.of(Boxes::class.java.name), "unwrap", mt(O, O)) }
            c.dup(); c.ifnonnull(end)
            c.pop()
            c.labelBinding(right)
            expr(n.right)
            c.labelBinding(end)
        }

        // xs ~ for { x | ... }   （本体から return で抜けない場合だけ）
        private fun inlineFor(n: NodeCall): Boolean {
            val (xs, fn) = CakeLinker.forShape(n, builtins) ?: return false
            val repeat = CakeLinker.isRepeat(n, builtins)
            ignoreValue(fn.block.children.lastOrNull())

            // a..b ~ for { ... } と n ~ repeat { ... } は、IntProgression を作らずに int で数える
            if (repeat || CakeLinker.irangeShape(xs, builtins) != null) {
                val i = c.allocateLocal(TypeKind.INT)
                val to = c.allocateLocal(TypeKind.INT)
                if (repeat) {
                    // 0 から n - 1 まで（n が 0 以下なら 1 回も回らない）
                    intArg(xs, xs); c.iconst_0(); c.invokestatic(ClassDesc.of("java.lang.Math"), "max", mt(CD_int, CD_int, CD_int))
                    c.iconst_1(); c.isub(); c.istore(to)
                    c.iconst_0(); c.istore(i)
                } else {
                    xs as NodeCall
                    intArg(xs.args[0], xs); c.istore(i)
                    intArg(xs.args[1], xs); c.istore(to)
                }
                val top = c.newLabel()
                val end = c.newLabel()
                c.iload(i); c.iload(to); c.if_icmpgt(end)
                c.labelBinding(top)
                inlineBlock(fn, fn.paramName ?: "it", fn.paramName != null, primInt = { c.iload(i) }) {
                    c.iload(i)
                    boxInt()
                }
                discard(fn.block.children.lastOrNull())
                c.iload(i); c.iload(to); c.if_icmpeq(end) // to が Int の最大値でもあふれない
                c.iinc(i, 1)
                c.goto_(top)
                c.labelBinding(end)
                unitValue()
                return true
            }

            expr(n.args[0])
            k(n)
            call("iter", MT_ITER)
            val iterSlot = c.allocateLocal(TypeKind.REFERENCE)
            c.astore(iterSlot)
            val top = c.newLabel()
            val end = c.newLabel()
            c.labelBinding(top)
            c.aload(iterSlot)
            c.invokeinterface(CD_ITERATOR, "hasNext", mt(CD_boolean))
            c.ifeq(end)
            inlineBlock(fn, fn.paramName ?: "it", fn.paramName != null) {
                c.aload(iterSlot)
                c.invokeinterface(CD_ITERATOR, "next", mt(CD_Object))
            }
            discard(fn.block.children.lastOrNull())
            c.goto_(top)
            c.labelBinding(end)
            unitValue()
            return true
        }

        // loop { ... }   （本体の値が true の間くり返す）
        private fun inlineLoop(n: NodeCall): Boolean {
            val fn = CakeLinker.loopShape(n, builtins) ?: return false

            val top = c.newLabel()
            c.labelBinding(top)
            inlineBlock(fn, "it", false) { unitValue() }
            call("isTrue", MT_IS_TRUE)
            c.ifne(top)
            unitValue()
            return true
        }
    }
}
