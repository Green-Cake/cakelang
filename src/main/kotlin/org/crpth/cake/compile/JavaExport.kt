package org.crpth.cake.compile

import org.crpth.cake.CakeError
import org.crpth.cake.CakeObject
import org.crpth.cake.node.*
import org.crpth.cake.type.CakeTypeObject
import java.lang.classfile.ClassBuilder
import java.lang.classfile.ClassFile
import java.lang.classfile.ClassSignature
import java.lang.classfile.CodeBuilder
import java.lang.classfile.MethodSignature
import java.lang.classfile.TypeKind
import java.lang.classfile.attribute.InnerClassInfo
import java.lang.classfile.attribute.InnerClassesAttribute
import java.lang.classfile.attribute.MethodParameterInfo
import java.lang.classfile.attribute.MethodParametersAttribute
import java.lang.classfile.attribute.SignatureAttribute
import java.lang.constant.ClassDesc
import java.lang.constant.ConstantDesc
import java.lang.constant.ConstantDescs.*
import java.lang.constant.MethodTypeDesc
import java.util.Optional

// ============================================================
// JavaExport — jar への書き出し: Cake の型と関数を、Java から普通のクラスとして使えるようにする
//
//   let Item: [name@String]      → class shop.Item（new Item("tea")、name()）
//   let discount@Int -> Self -> … → item.discount(10)
//   trait                        → interface（メソッドは default。Java で実装することはできない）
//   enum                         → sealed interface shop.Shape と、入れ子の Shape.Circle
//   namespace Util               → パッケージ shop.util。中の型は shop.util.Point、関数と変数は shop.util.Util の static メソッド
//   直下の関数と変数                → 入口のクラス shop.Shop の static メソッド
//
// 値の計算はすべて CakeApi を通して Cake の関数を呼ぶ。ここでは名前と型を付けるだけ。
// コンパイラの内部で使うメソッドは synthetic にして、javac から見えないようにする。
// ============================================================

class JavaExport(private val checker: CakeTypeChecker, private val p: ProgramAst, private val pkg: String, private val entry: String) {

    /** 型のノードの番号 → クラスの名前（p.javaNames）*/
    val names = LinkedHashMap<Int, String>()
    private val paths = HashMap<Int, String>()                  // 型のノードの番号 → Cake での道筋（Shape.Circle）
    private val inner = LinkedHashMap<String, Pair<String, String>>() // 入れ子のクラス → (外側, 名前)
    private val interfaces = HashSet<String>()
    private val spaces = ArrayList<Triple<String, String, NsInfo>>()  // namespace の (クラスの名前, 道筋, 中身)
    private val packages = HashSet<String>()                    // namespace のパッケージ
    private val classNames = HashSet<String>()                  // 型の外に置くクラスの名前（パッケージの名前と重ならないように先に集める）
    private val roots = LinkedHashMap<String, Binding>()        // 入口のクラスに置く関数と変数
    private val used = hashSetOf(entry.lowercase())             // Windows のファイル名は大文字と小文字を区別しない

    private val cdEntry = ClassDesc.of(entry)

    init {
        for (n in p.declared) if (checker.global(n)?.let { prune(it.scheme.ty) } is TTypeValue) classNames += "$pkg.$n"
        for (f in p.files) {
            val library = f.display.startsWith("<")
            if (library && ("operators" in f.display || "dict.cake" in f.display)) continue // Eq や Add の interface は、内部の名前のまま。Dict と Set は Map と Set になる
            for (n in f.ast.children) {
                val declared = when (n) {
                    is NodeVarDecl -> listOf(n.name)
                    is NodeNamespace -> listOf(n.name)
                    is NodeDestructure -> n.names
                    else -> emptyList()
                }
                for (name in declared) {
                    val b = checker.global(name) ?: continue
                    if (!place(name, b, null, "", pkg) && !library) roots.putIfAbsent(name, b)
                }
            }
        }
    }

    /** 型と namespace なら、クラスの名前を決める。それ以外の値なら false。outer … 外側の型のクラス。space … 型の外なら、置くパッケージ */
    private fun place(name: String, b: Binding, outer: String?, path0: String, space: String): Boolean {
        val path = path0 + name
        val t = prune(b.scheme.ty)
        if (t !is TTypeValue && t !is TNs) return false
        val node: INode? = when (val e = (t as? TTypeValue)?.of) {
            is TypeEntity.Record -> e.def.node
            is TypeEntity.Enum -> e.def.node
            is TypeEntity.Trait -> e.def.node
            else -> null
        }
        val i = node?.let { p.index[it] }
        if (t is TTypeValue && (i == null || i in names)) return true // 組み込みや Java の型と、別名
        if (t is TNs && spaces.any { it.third === t.ns }) return true
        if (!isJavaName(name)) return true
        if (t is TNs && outer == null) { packageOf(name, t.ns, "$path.", space); return true }
        val cls = if (outer == null) "$space.$name" else "$outer\$$name"
        if (!used.add(cls.lowercase())) return true
        if (outer != null) inner[cls] = outer to name
        if (i != null) { names[i] = cls; paths[i] = path }
        val members = when (val e = (t as? TTypeValue)?.of) {
            is TypeEntity.Record -> e.def.ns
            is TypeEntity.Enum -> { interfaces += cls; e.def.variants.forEach { (v, d) ->
                val vi = p.index[d.node!!]!!
                val vc = "$cls\$$v"
                if (used.add(vc.lowercase())) { names[vi] = vc; paths[vi] = "$path.$v"; inner[vc] = cls to v }
            }; e.def.base?.ns }
            is TypeEntity.Trait -> { interfaces += cls; null }
            else -> (t as TNs).ns.also { spaces += Triple(cls, path, it) }
        }
        members?.members?.forEach { (m, mb) -> if (m != "Self" && m != "Super") place(m, mb, cls, "$path.", space) }
        return true
    }

    /** namespace Hoge { … } → パッケージ <space>.hoge。関数と変数は、その中のクラス Hoge（同じ名前の型があれば HogeModule）*/
    private fun packageOf(name: String, ns: NsInfo, path: String, space: String) {
        var sub = "$space.${packageName(name)}"
        // 同じ名前のクラスがあると、Java からパッケージの中を指せない
        while (sub in classNames || !packages.add(sub)) sub += "_"
        val types = ns.members.filter { (m, b) -> m != "Self" && !isValue(b) }
        for ((m, b) in types) if (prune(b.scheme.ty) is TTypeValue) classNames += "$sub.$m"
        for ((m, b) in types) place(m, b, null, path, sub)
        var cls = "$sub.$name"
        while (!used.add(cls.lowercase())) cls += "Module"
        spaces += Triple(cls, path.dropLast(1), ns)
    }

    // ---------- 型 ----------

    /** Java での型。sig はジェネリクスを含む形、conv は CakeApi の値の直し方 */
    private class JT(val desc: ClassDesc, val sig: String, val conv: String) {
        val prim get() = ST.ofDesc(desc)
        val boxedSig get() = prim?.boxDesc?.descriptorString() ?: sig
        val void get() = conv == "V"
    }

    /** self … Self の型（trait の中では null のまま）。subst … trait の型引数 → 実際の型。vars … 使えるクラスの型引数 */
    private inner class Ctx(val self: Ty?, val subst: Map<TParam, Ty>, val classVars: List<TParam>) {
        val used = LinkedHashMap<TParam, String>()
        fun variable(x: TParam): String {
            if (x in classVars) return varName(classVars, x)
            return used.getOrPut(x) {
                val taken = classVars.map { varName(classVars, it) } + used.values
                generateSequence(0) { it + 1 }.map { if (it == 0) x.name else x.name + it }.first { it !in taken }
            }
        }
        fun declare(): String = if (used.isEmpty()) "" else used.values.joinToString("", "<", ">") { "$it:Ljava/lang/Object;" }

        fun of(t0: Ty): JT = when (val t = prune(t0)) {
            is TCon -> when (t.name) {
                "Unit" -> JT(CD_Object, "Ljava/lang/Void;", "V")
                "String" -> JT(CD_String, CD_String.descriptorString(), ".")
                "Seq" -> of(t.args.firstOrNull() ?: TDyn).let { JT(CD_List, "Ljava/util/List<${it.boxedSig}>;", "L${it.conv}") }
                else -> ST.ofName(t.name)?.takeIf { it.prim }?.let { JT(it.desc, it.desc.descriptorString(), ".") } ?: any()
            }
            is TFun -> { val a = of(t.p); val b = of(t.r); JT(CD_FUNCTION, "Ljava/util/function/Function<${a.boxedSig}${b.boxedSig}>;", "F${a.conv}${b.conv}") }
            is TParam -> subst[t]?.let(::of) ?: JT(CD_Object, "T${variable(t)};", "D")
            is TRec -> if (isDictFile(t.def.node) && t.def.name == "Dict") { val k = of(t.args[0]); val v = of(t.args[1]); JT(CD_MAP, "Ljava/util/Map<${k.boxedSig}${v.boxedSig}>;", "M${k.conv}${v.conv}") }
                else if (isDictFile(t.def.node) && t.def.name == "Set") of(t.args[0]).let { JT(CD_SET, "Ljava/util/Set<${it.boxedSig}>;", "S${it.conv}") }
                else named(t.def.node, t.args, CakeLinker::recordClassName)
            is TTrait -> if (t.isSelf && self != null) of(self) else named(t.def.node, t.args, CakeCompiler::traitIfaceName)
            is TEnum ->
                if (t.def.node != null && t.def.node in p.index) named(t.def.node, t.args, CakeCompiler::enumIfaceName)
                else if (t.def.name == "Maybe") of(t.args.firstOrNull() ?: TDyn).let { JT(CD_OPTIONAL, "Ljava/util/Optional<${it.boxedSig}>;", "O${it.conv}") }
                else opaque()
            is TJava -> if (t.clazz.isPrimitive || !java.lang.reflect.Modifier.isPublic(t.clazz.modifiers)) opaque()
                else ClassDesc.ofDescriptor(t.clazz.descriptorString()).let { JT(it, it.descriptorString(), ".") }
            is TTypeValue, is TNs -> opaque()
            is TMeta, is TDyn -> any()
        }
        private fun isDictFile(n: INode?) = n?.pos?.file == "<PRELUDE dict.cake>"
        private fun any() = JT(CD_Object, CD_Object.descriptorString(), "D")
        private fun opaque() = JT(CD_Object, CD_Object.descriptorString(), ".")
        fun named(node: INode?, args: List<Ty>, nameOf: (String, Int, ProgramAst) -> String): JT {
            val i = node?.let { p.index[it] } ?: return opaque()
            val d = ClassDesc.of(nameOf(entry, i, p))
            return JT(d, d.descriptorString().dropLast(1) + (if (args.isEmpty()) "" else args.joinToString("", "<", ">") { of(it).boxedSig }) + ";", ".")
        }
    }

    private fun varName(all: List<TParam>, x: TParam) = if (all.count { it.name == x.name } > 1) x.name + all.indexOf(x) else x.name
    private fun declareClass(ps: List<TParam>) = if (ps.isEmpty()) "" else ps.joinToString("", "<", ">") { "${varName(ps, it)}:Ljava/lang/Object;" }

    // ---------- メソッド ----------

    /** 1つのクラスに作ったメソッド（名前と引数の型）。重なるものは作らない */
    private inner class Methods(val cb: ClassBuilder, val iface: Boolean) {
        val done = HashSet<String>()

        fun add(name: String, static: Boolean, ps: List<JT>, paramNames: List<String?>, ret: JT, vars: String, throws: Boolean = false, code: (CodeBuilder) -> Unit) {
            val jname = if (name in RESERVED || javax.lang.model.SourceVersion.isKeyword(name)) name + "_" else name
            if (!isJavaName(jname)) return
            val desc = MethodTypeDesc.of(if (ret.void) CD_void else ret.desc, ps.map { it.desc })
            if (!done.add(jname + desc.parameterList().joinToString("", "(", ")") { it.descriptorString() })) return
            cb.withMethod(jname, desc, ClassFile.ACC_PUBLIC or if (static) ClassFile.ACC_STATIC else 0) { mb ->
                mb.with(SignatureAttribute.of(MethodSignature.parseFrom(vars + ps.joinToString("", "(", ")") { it.sig } + if (ret.void) "V" else ret.sig)))
                if (ps.isNotEmpty()) mb.with(parameterNames(paramNames, ps.size))
                if (throws) mb.with(java.lang.classfile.attribute.ExceptionsAttribute.ofSymbols(ClassDesc.of("java.lang.Exception")))
                mb.withCode(code)
            }
        }

        /** 道筋 path の値か関数を、static メソッドにする */
        fun static(name: String, path: String, b: Binding, classVars: List<TParam> = emptyList()) {
            if (b.overload) { b.cands.forEach { c -> static(name, path, Binding(c.scheme ?: return@forEach, false, decl = c.decl), classVars) }; return }
            val ctx = Ctx(null, emptyMap(), emptyList())
            val (ps, r) = split(b.scheme.ty, Int.MAX_VALUE)
            invoke(name, true, ps, r, ctx, b.decl) { c -> c.loadConstant(cdEntry); c.loadConstant(path as ConstantDesc) }
        }

        /** self を最後に受け取るメンバーを、インスタンスメソッドにする。chain … self までの引数の数（0 なら値そのもの）*/
        fun member(name: String, t: Ty, chain: Int, ctx: Ctx, decl: NodeVarDecl?) {
            val (ps, r) = split(t, chain)
            if (ps.size != chain) return
            invoke(name, false, ps.dropLast(1), r, ctx, decl) { c -> c.aload(0); c.checkcast(CD_CAKEOBJECT); c.loadConstant(name as ConstantDesc) }
        }

        private fun invoke(name: String, static: Boolean, params: List<Ty>, r: Ty, ctx: Ctx, decl: NodeVarDecl?, head: (CodeBuilder) -> Unit) {
            val all = params.map(ctx::of)
            // Result<T> を返す関数は、Java では T を返し、失敗なら例外を投げる
            val inner = (prune(r) as? TEnum)?.takeIf { it.def.name == "Result" && it.def.node !in p.index }?.args?.first()
            val ret = ctx.of(inner ?: r)
            val shown = all.withIndex().filter { !it.value.void } // Unit の引数は、Java では受け取らない
            val pnames = paramNames(decl)
            val conv = all.joinToString("") { it.conv } + (if (inner != null) "R" else "") + ret.conv
            add(name, static, shown.map { it.value }, shown.map { pnames.getOrNull(it.index) }, ret, ctx.declare(), inner != null) { c ->
                head(c)
                c.loadConstant(conv as ConstantDesc)
                pack(c, shown.map { it.value }, if (static) 0 else 1)
                c.invokestatic(CD_API, if (static) "call" else "member",
                    if (static) MethodTypeDesc.of(CD_Object, CD_Class, CD_String, CD_String, CD_Object.arrayType())
                    else MethodTypeDesc.of(CD_Object, CD_CAKEOBJECT, CD_String, CD_String, CD_Object.arrayType()))
                giveBack(c, ret)
            }
        }
    }

    /** 引数 ps をすべて Object[] に入れる */
    private fun pack(c: CodeBuilder, ps: List<JT>, first: Int) {
        c.loadConstant(ps.size as ConstantDesc); c.anewarray(CD_Object)
        var slot = first
        ps.forEachIndexed { j, t ->
            c.dup(); c.loadConstant(j as ConstantDesc)
            slot = load(c, t, slot)
            t.prim?.let { c.boxPrim(it) }
            c.aastore()
        }
    }

    private fun load(c: CodeBuilder, t: JT, slot: Int): Int {
        val k = t.prim?.tk ?: TypeKind.REFERENCE
        c.loadLocal(k, slot)
        return slot + k.slotSize()
    }

    private fun giveBack(c: CodeBuilder, ret: JT) {
        if (ret.void) { c.pop(); c.return_(); return }
        cast(c, ret.desc)
        c.return_(ret.prim?.tk ?: TypeKind.REFERENCE)
    }

    private fun cast(c: CodeBuilder, d: ClassDesc) {
        val k = ST.ofDesc(d)
        if (k != null) c.unboxExact(k) else if (d != CD_Object) c.checkcast(d)
    }

    private fun parameterNames(names: List<String?>, n: Int): MethodParametersAttribute {
        val seen = HashSet<String>()
        return MethodParametersAttribute.of(List(n) { i ->
            val x = names.getOrNull(i)?.takeIf { isJavaName(it) && seen.add(it) } ?: "p$i"
            MethodParameterInfo.ofParameter(Optional.of(x), 0)
        })
    }

    /** a -> b -> r を、最大 n 個の引数と残りに分ける */
    private fun split(t0: Ty, n: Int): Pair<List<Ty>, Ty> {
        val ps = ArrayList<Ty>()
        var t = prune(t0)
        while (t is TFun && ps.size < n) { ps += t.p; t = prune(t.r) }
        return ps to t
    }

    /** { a, b | … } の引数の名前 */
    private fun paramNames(decl: NodeVarDecl?): List<String?> {
        val out = ArrayList<String?>()
        var f = decl?.init as? NodeFunction
        while (f?.paramName != null) { out += f.paramName; f = f.block.children.singleOrNull() as? NodeFunction }
        return out
    }

    private fun mentionsSelf(t0: Ty): Boolean = when (val t = prune(t0)) {
        is TTrait -> t.isSelf || t.args.any(::mentionsSelf)
        is TFun -> mentionsSelf(t.p) || mentionsSelf(t.r)
        is TCon -> t.args.any(::mentionsSelf)
        is TRec -> t.args.any(::mentionsSelf)
        is TEnum -> t.args.any(::mentionsSelf)
        else -> false
    }

    // ---------- クラスごと ----------

    /** 入れ子のクラスと、その外側に付ける情報（javac が Shape.Circle と書けるように）*/
    private fun innerClasses(cb: ClassBuilder, cls: String) {
        val own = inner.filter { (k, v) -> v.first == cls || cls == k || cls.startsWith("$k\$") }
        if (own.isEmpty()) return
        cb.with(InnerClassesAttribute.of(own.map { (k, v) ->
            InnerClassInfo.of(ClassDesc.of(k), Optional.of(ClassDesc.of(v.first)), Optional.of(v.second),
                ClassFile.ACC_PUBLIC or ClassFile.ACC_STATIC or if (k in interfaces) ClassFile.ACC_INTERFACE or ClassFile.ACC_ABSTRACT else 0)
        }))
    }

    /** 入口のクラスに、直下の関数と変数を足す */
    fun entryMembers(cb: ClassBuilder) {
        val ms = Methods(cb, false)
        ms.done += "main([Ljava/lang/String;)"
        for ((name, b) in roots) ms.static(name, name, b)
    }

    /** namespace のクラス: 名前 → 中身を作る関数 */
    fun namespaces(): List<Pair<String, (ClassBuilder) -> Unit>> = spaces.filter { s -> s.third.members.values.any(::isValue) }.map { (cls, path, ns) ->
        cls to { cb: ClassBuilder ->
            innerClasses(cb, cls)
            val ms = Methods(cb, false)
            for ((m, b) in ns.members) if (isValue(b)) ms.static(m, "$path.$m", b)
        }
    }

    private fun isValue(b: Binding) = prune(b.scheme.ty).let { it !is TTypeValue && it !is TNs }

    fun traitMembers(cb: ClassBuilder, i: Int, td: TTraitDef) {
        innerClasses(cb, CakeCompiler.traitIfaceName(entry, i, p))
        cb.with(SignatureAttribute.of(ClassSignature.parseFrom(declareClass(td.params) + "Ljava/lang/Object;")))
        val ms = Methods(cb, true)
        for ((m, k) in td.dispatchMembers()) {
            val b = td.ns.members[m] ?: continue
            if (td.isProperty(m)) property(ms, m, b, Ctx(null, emptyMap(), td.params))
            else ms.member(m, b.scheme.ty, selfArity(b.scheme.ty, k), Ctx(null, emptyMap(), td.params), td.defaultDecls[m])
        }
    }

    /** trait のメンバーの、self までの引数の数（eq@Self -> Self -> Bool は、最後の Self が self）*/
    private fun selfArity(t: Ty, k: Int): Int =
        maxOf(k, split(t, Int.MAX_VALUE).first.indexOfLast { x -> prune(x).let { it is TTrait && it.isSelf } } + 1)

    /** let x@Int: 引数のないメソッド */
    private fun property(ms: Methods, m: String, b: Binding, ctx: Ctx) = ms.member(m, TFun(TDyn, b.scheme.ty), 1, ctx, null)

    fun enumMembers(cb: ClassBuilder, i: Int, n: NodeEnum) {
        val cls = CakeCompiler.enumIfaceName(entry, i, p)
        val def = checker.enumDefs[n] ?: return
        innerClasses(cb, cls)
        val base = def.base
        val self = Ctx(TEnum(def, def.params), base?.let(::traitSubst).orEmpty(), def.params)
        val supers = base?.let { b -> (b.traits.filter { it.node != null && it.node in p.index }.map { self.of(TTrait(it, b.traitArgs[it] ?: it.params.map { TDyn })).sig } +
            b.javaIfaces.map { javaSig(b, it, self) }).distinct() }.orEmpty()
        cb.with(SignatureAttribute.of(ClassSignature.parseFrom(declareClass(def.params) + "Ljava/lang/Object;" + supers.joinToString(""))))
        val path = paths[i] ?: return
        val ms = Methods(cb, true)
        // 共通のメンバー: 値のバリアントの実装を呼ぶ default メソッド。self を受け取らないものは static
        val plan = base?.javaPlan?.overrides.orEmpty().map { it.first }.toSet()
        for ((m, b) in base?.ns?.members.orEmpty()) {
            if (m == "Self" || !isValue(b) || m in plan) continue
            fun ctx() = Ctx(TEnum(def, def.params), traitSubst(base!!), def.params)
            when {
                b.overload -> for (cand in b.cands) {
                    val s = cand.scheme ?: continue
                    val k = (cand.decl.init as? NodeFunction)?.let(CakeLinker::selfChainOf) ?: 0
                    if (k >= 1) ms.member(m, s.ty, k, ctx(), cand.decl) else ms.static(m, "$path.$m", Binding(s, false, decl = cand.decl))
                }
                base!!.isPropertyHere(m) -> property(ms, m, b, ctx())
                b.selfChain >= 1 -> ms.member(m, b.scheme.ty, b.selfChain, ctx(), b.decl)
                else -> ms.static(m, "$path.$m", b)
            }
        }
        // フィールドのないバリアント: Shape.Empty()
        for ((v, d) in def.variants) if (d.fields.isEmpty()) {
            val ctx = Ctx(null, emptyMap(), emptyList())
            val ret = ctx.of(TEnum(def, def.params))
            ms.add(v, true, emptyList(), emptyList(), ret, ctx.declare()) { c ->
                c.loadConstant(cdEntry); c.loadConstant("$path.$v" as ConstantDesc)
                c.invokestatic(CD_API, "constant", MethodTypeDesc.of(CD_Object, CD_Class, CD_String))
                giveBack(c, ret)
            }
        }
    }

    private fun traitSubst(def: TRecordDef): Map<TParam, Ty> = def.traits.flatMap { t -> t.params.zip(def.traitArgs[t] ?: t.params.map { TDyn }) }.toMap()

    /** 型 def が継承・実装した Java の型（@Comparator<String> のように書いた型引数を付ける）*/
    private fun javaSig(def: TRecordDef, c: Class<*>, ctx: Ctx): String {
        val args = def.javaArgs[c].orEmpty()
        val d = c.descriptorString()
        return if (args.isEmpty() || args.size != c.typeParameters.size) d else d.dropLast(1) + args.joinToString("", "<", ">") { ctx.of(it).boxedSig } + ";"
    }

    /** レコードのクラスに足すもの（RecordClassGen が呼ぶ）*/
    inner class Record(private val i: Int, private val def: TRecordDef) {
        private val cls = CakeLinker.recordClassName(entry, i, p)
        private val self = ClassDesc.of(cls)
        private fun ctx() = Ctx(TRec(def, def.params), traitSubst(def), def.params)

        fun generate(cb: ClassBuilder, shape: RecordShape, superDesc: ClassDesc, ifaces: List<ClassDesc>, javaMethods: Set<String>) {
            innerClasses(cb, cls)
            cb.with(SignatureAttribute.of(ClassSignature.parseFrom(classSignature(superDesc, ifaces))))
            if (def.baseOf != null) return // enum の共通の型: メンバーは enum の interface にある
            val ms = Methods(cb, false)
            constructor(cb, ms, shape)

            // フィールド: 継承したものは、親のクラスのメソッドを使う
            for (s in shape.declared) {
                if (s.name in javaMethods) continue
                val ty = def.fields.first { it.first == s.name }.second
                val ctx = ctx()
                val t = ctx.of(ty)
                ms.add(s.name, false, emptyList(), emptyList(), t, "") { c ->
                    c.aload(0); c.getfield(self, s.jvm, s.desc)
                    if (s.desc == t.desc && t.conv == ".") { c.return_(t.prim?.tk ?: TypeKind.REFERENCE); return@add }
                    ST.ofDesc(s.desc)?.let { c.boxPrim(it) }
                    c.loadConstant(t.conv as ConstantDesc)
                    c.aload(0); c.checkcast(CD_CAKEOBJECT)
                    c.invokestatic(CD_API, "result", MethodTypeDesc.of(CD_Object, CD_Object, CD_String, CD_CAKEOBJECT))
                    giveBack(c, t)
                }
            }

            val plan = def.javaPlan?.overrides.orEmpty().map { it.first }.toSet()
            val traitOf = def.traits.filter { it.node != null && it.node in p.index }.flatMap { t -> t.dispatchMembers().map { it.first to t } }.groupBy({ it.first }, { it.second })
            for ((m, b) in def.ns.members) {
                if (m == "Self" || m == "Super" || !isValue(b) || m in plan) continue
                if (def.parent?.let { it.baseOf != null && m in it.ns.members } == true) continue // enum の共通のメンバーは、interface のメソッドを使う
                if (b.overload) {
                    for (cand in b.cands) {
                        val s = cand.scheme ?: continue
                        val k = (cand.decl.init as? NodeFunction)?.let(CakeLinker::selfChainOf) ?: 0
                        if (k >= 1) ms.member(m, s.ty, k, ctx(), cand.decl)
                        else paths[i]?.let { ms.static(m, "$it.$m", Binding(s, false, decl = cand.decl)) }
                    }
                    continue
                }
                // trait のメンバーは、interface の default メソッドを使う。Self を受け渡しするものだけ、この型で作り直す
                val ts = traitOf[m].orEmpty()
                if (ts.size == 1 && ts[0].let { t -> t.isProperty(m) || t.ns.members[m]?.let { tb -> split(tb.scheme.ty, selfArity(tb.scheme.ty, tb.selfChain)).let { (ps, r) -> ps.dropLast(1).none(::mentionsSelf) && !mentionsSelf(r) } } == true }) continue
                when {
                    ts.any { it.isProperty(m) } || def.ancestors().any { it.isPropertyHere(m) } -> property(ms, m, b, ctx())
                    b.selfChain >= 1 -> ms.member(m, b.scheme.ty, b.selfChain, ctx(), b.decl)
                    else -> paths[i]?.let { ms.static(m, "$it.$m", b) }
                }
            }
        }

        private fun classSignature(superDesc: ClassDesc, ifaces: List<ClassDesc>): String {
            val ctx = ctx()
            val known = HashMap<ClassDesc, String>()
            fun put(t: JT) { known[t.desc] = t.sig }
            def.parent?.let { put(ctx.of(TRec(it, def.parentArgs))) }
            def.enumOf?.let { put(ctx.of(TEnum(it, def.params))) }
            for (t in def.traits) if (t.node != null) put(ctx.of(TTrait(t, def.traitArgs[t] ?: t.params.map { TDyn })))
            for (c in def.javaIfaces + listOfNotNull(def.javaParent)) known[ClassDesc.ofDescriptor(c.descriptorString())] = javaSig(def, c, ctx)
            return declareClass(def.params) + (listOf(superDesc) + ifaces).joinToString("") { known[it] ?: it.descriptorString() }
        }

        private fun constructor(cb: ClassBuilder, ms: Methods, shape: RecordShape) {
            val path = paths[i] ?: return
            if (def.enumOf != null && def.fields.isEmpty()) return // 値は1つだけ（Shape.Empty()）
            val own = def.fields.take(def.ownCount)
            val ctx = ctx()
            val ps = own.map { ctx.of(it.second) }
            if (shape.javaBase != null) { // Java の親の引数は Cake の式で決まるので、関数として作る
                val c0 = Ctx(null, emptyMap(), emptyList())
                val ps0 = own.map { c0.of(it.second) }
                val ret = c0.of(TRec(def, def.params))
                val conv = (if (ps0.isEmpty()) "V" else ps0.joinToString("") { it.conv }) + "."
                if (ps0.any { it.void }) return
                ms.add("create", true, ps0, own.map { it.first }, ret, c0.declare()) { c ->
                    c.loadConstant(cdEntry); c.loadConstant(path as ConstantDesc); c.loadConstant(conv as ConstantDesc)
                    pack(c, ps0, 0)
                    c.invokestatic(CD_API, "call", MethodTypeDesc.of(CD_Object, CD_Class, CD_String, CD_String, CD_Object.arrayType()))
                    giveBack(c, ret)
                }
                return
            }
            val desc = MethodTypeDesc.of(CD_void, ps.map { it.desc })
            cb.withMethod(INIT_NAME, desc, ClassFile.ACC_PUBLIC) { mb ->
                mb.with(SignatureAttribute.of(MethodSignature.parseFrom(ctx.declare() + ps.joinToString("", "(", ")V") { it.sig })))
                if (ps.isNotEmpty()) mb.with(parameterNames(own.map { it.first }, ps.size))
                mb.withCode { c ->
                    fun type() {
                        c.loadConstant(cdEntry); c.loadConstant(path as ConstantDesc)
                        c.invokestatic(CD_API, "type", MethodTypeDesc.of(CD_TYPE, CD_Class, CD_String))
                    }
                    /** 引数 j を、フィールドの値に直して積む */
                    fun arg(j: Int, slot: Int): Int {
                        val next = load(c, ps[j], slot)
                        val k = ps[j].prim
                        if (k != null) c.boxPrim(k)
                        else { c.loadConstant(ps[j].conv as ConstantDesc); c.loadConstant(cdEntry); c.invokestatic(CD_API, "field", MethodTypeDesc.of(CD_Object, CD_Object, CD_String, CD_Class)) }
                        return next
                    }
                    c.aload(0); type()
                    var slot = 1
                    if (shape.parent == null) {
                        ps.indices.forEach { j -> slot = arg(j, slot); cast(c, shape.fields[j].desc) }
                    } else {
                        val all = 1 + ps.sumOf { (it.prim?.tk ?: TypeKind.REFERENCE).slotSize() }
                        type()
                        c.loadConstant(ps.size as ConstantDesc); c.anewarray(CD_Object)
                        ps.indices.forEach { j -> c.dup(); c.loadConstant(j as ConstantDesc); slot = arg(j, slot); c.aastore() }
                        c.invokestatic(CD_API, "allFields", MethodTypeDesc.of(CD_Object.arrayType(), CD_TYPE, CD_Object.arrayType()))
                        c.astore(all)
                        shape.fields.forEachIndexed { j, f -> c.aload(all); c.loadConstant(j as ConstantDesc); c.aaload(); cast(c, f.desc) }
                    }
                    c.invokespecial(self, INIT_NAME, MethodTypeDesc.of(CD_void, listOf(CD_TYPE) + shape.fields.map { it.desc }))
                    c.return_()
                }
            }
        }
    }

    companion object {
        private val CD_API = ClassDesc.of(CakeApi::class.java.name)
        private val CD_TYPE = ClassDesc.of(CakeTypeObject::class.java.name)
        private val CD_CAKEOBJECT = ClassDesc.of(CakeObject::class.java.name)
        private val CD_FUNCTION = ClassDesc.of("java.util.function.Function")
        private val CD_MAP = ClassDesc.of("java.util.Map")
        private val CD_SET = ClassDesc.of("java.util.Set")
        private val CD_OPTIONAL = ClassDesc.of("java.util.Optional")

        /** Object と、ランタイムのクラスのメソッドと重なる名前（_ を付ける）*/
        private val RESERVED = setOf("getClass", "hashCode", "equals", "toString", "clone", "finalize", "wait", "notify", "notifyAll", "getType", "cakeField")

        fun isJavaName(s: String) = javax.lang.model.SourceVersion.isIdentifier(s) && !javax.lang.model.SourceVersion.isKeyword(s) && '$' !in s

        /** ファイル名 my-shop → クラスの名前 MyShop */
        fun className(file: String): String =
            file.split(Regex("[^\\p{L}\\p{N}_]+")).filter { it.isNotEmpty() }.joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }
                .let { if (isJavaName(it)) it else "_$it" }

        fun packageName(file: String): String = className(file).lowercase().let { if (isJavaName(it)) it else it + "_" }

        fun checkPackage(name: String) {
            if (name.isEmpty() || !name.split('.').all(::isJavaName)) throw CakeError("パッケージの名前にできません: $name", null)
        }
    }
}
