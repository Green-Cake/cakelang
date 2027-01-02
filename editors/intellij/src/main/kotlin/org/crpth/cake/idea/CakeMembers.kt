package org.crpth.cake.idea

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.psi.PsiElement
import com.intellij.psi.search.FileTypeIndex
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.LocalSearchScope
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.ModificationTracker
import com.intellij.psi.PsiManager
import org.crpth.cake.compile.CakeCheck
import org.crpth.cake.idea.CakeTypes as T

/** 型も見て、名前がどの宣言を指すかと、一緒に名前を変える宣言を調べる */
object CakeMembers {
    /** sure でなければ、型が分からず、名前だけで探したもの */
    class Found(val targets: List<CakeNamed>, val sure: Boolean)

    fun resolve(e: CakeReferenceElement): Found {
        val name = e.text
        return when (CakeScopes.position(e)) {
            CakeScopes.Position.PLAIN -> variants(e) ?: Found(CakeScopes.resolve(e), true)
            CakeScopes.Position.QUALIFIED -> qualified(e, name)
            CakeScopes.Position.MEMBER -> typed(e, CakeScopes.previous(e)!!.let { d -> CakeScopes.previous(d)?.takeIf { it.elementType == T.KEYWORDS["super"] } ?: d }, name) ?: Found(CakeScopes.resolve(e), false)
            CakeScopes.Position.COPY -> copied(e, name) ?: Found(CakeScopes.resolve(e), false)
        }
    }

    /** match の枝に書いた、enum の名前のないバリアント。ほかの枝のバリアントもそろっている enum を探す */
    private fun variants(e: CakeReferenceElement): Found? {
        val name = e.text
        if (!name[0].isUpperCase() || !inPattern(e)) return null
        val all = CakeScopes.visibleFiles(e.containingFile as CakeFile).flatMap { variantsIn(it) }
        val found = all.filter { it.name == name }.ifEmpty { return null }
        val arms = generateSequence(e.parent) { it.parent }.firstOrNull { it.elementType == T.ARM }?.parent?.children.orEmpty()
        val names = arms.mapNotNull { a -> (a.children.firstOrNull() as? CakeReferenceElement)?.takeIf { it.text[0].isUpperCase() && CakeScopes.next(it).elementType != T.DOT }?.text }
        val fit = found.filter { v -> v.parent.children.mapNotNull { (it as? CakeNamed)?.name }.containsAll(names) }.ifEmpty { found }
        // 同じ名前のレコードの型もあると、値の型しだいになる
        val records = CakeScopes.resolve(e).filter { it.kind != T.VARIANT }
        return Found((fit + records).distinct(), fit.size == 1 && records.isEmpty())
    }

    private fun variantsIn(f: CakeFile): List<CakeNamed> = CachedValuesManager.getCachedValue(f) {
        CachedValueProvider.Result.create(PsiTreeUtil.findChildrenOfType(f, CakeNamed::class.java).filter { it.kind == T.VARIANT }, f)
    }

    /** match の枝の => の前か、let P[a]: v の : の前か */
    private fun inPattern(e: PsiElement): Boolean {
        var child = e
        while (true) {
            val p = child.parent ?: return false
            val end = when (p.elementType) { T.ARM -> listOf(T.FAT_ARROW, T.BAR); T.PATTERN_DECLARATION -> listOf(T.COLON); T.GROUP -> null; else -> return false }
            if (end != null) return generateSequence(child.prevSibling) { it.prevSibling }.none { it.elementType in end }
            child = p
        }
    }

    /** T.m の m。T の親や trait のものも */
    private fun qualified(e: CakeReferenceElement, name: String): Found {
        val left = CakeScopes.previous(e)?.let(CakeScopes::previous)
        val owners = when {
            left is CakeReferenceElement -> resolve(left).let { f -> if (!f.sure) return Found(CakeScopes.resolve(e), false) else f.targets }
            left.elementType == T.KEYWORDS["Self"] -> listOfNotNull(generateSequence(e.parent) { it.parent }.firstOrNull { isType(it) || it.elementType == T.NAMESPACE_DECLARATION } as CakeNamed?).flatMap(::bundle)
            left.elementType == T.KEYWORDS["Super"] -> enclosingType(e)?.let(::supers).orEmpty()
            else -> return Found(CakeScopes.resolve(e), false)
        }
        if (owners.isEmpty()) return Found(emptyList(), true) // Java か組み込みの型
        if (owners.any { it is CakeDeclaration && !it.isType }) return Found(CakeScopes.resolve(e), false) // let A: B のような別名
        return Found(owners.flatMap { if (isType(it)) lookup(it, name) else members(it).filter { m -> m.name == name } }.distinct(), true)
    }

    private fun enclosingType(e: PsiElement): CakeNamed? =
        generateSequence(e.parent) { it.parent }.firstOrNull(::isType) as CakeNamed?

    private fun isType(e: PsiElement) = e is CakeDeclaration && e.isType || e.elementType == T.VARIANT

    /** 型 t のメンバー name。なければ、親と trait のもの */
    private fun lookup(t: CakeNamed, name: String, seen: MutableSet<CakeNamed> = HashSet()): List<CakeNamed> {
        if (!seen.add(t)) return emptyList()
        return members(t).filter { it.name == name }.ifEmpty { supers(t).firstNotNullOfOrNull { s -> lookup(s, name, seen).ifEmpty { null } }.orEmpty() }
    }

    /** 型の本体と、同じ名前の namespace で宣言したもの */
    private fun members(t: CakeNamed): List<CakeNamed> =
        bundle(t).flatMap(CakeScopes::membersOf).distinct()

    /** 同じ所で宣言した、同じ名前の型と namespace */
    private fun bundle(t: CakeNamed): List<CakeNamed> {
        if (t.kind == T.VARIANT) return listOf(t)
        val scopes = if (t.parent is CakeFile) scope(t.containingFile as CakeFile) else listOf(t.parent)
        return scopes.flatMap { CakeScopes.declared(it) }.filter { it.name == t.name && (isType(it) || it.kind == T.NAMESPACE_DECLARATION) }.ifEmpty { listOf(t) }
    }

    /** <- の親、@Trait { … }、impl<Trait> x@型、バリアントの enum */
    private fun supers(t: CakeNamed): List<CakeNamed> = CachedValuesManager.getCachedValue(t) {
        val refs = ArrayList<CakeReferenceElement>()
        fun path(from: PsiElement?) { // A.B の B
            var r = from as? CakeReferenceElement ?: return
            while (CakeScopes.next(r).elementType == T.DOT) r = CakeScopes.next(CakeScopes.next(r)!!) as? CakeReferenceElement ?: return
            refs += r
        }
        generateSequence(t.firstChild) { it.nextSibling }.filter { it.elementType == T.OPERATOR && it.text == "<-" }.forEach { path(CakeScopes.next(it)) }
        for (b in t.children) {
            if (b.elementType == T.BLOCK) for (i in b.children) if (i.elementType == T.IMPLEMENTATION) path(i.children.firstOrNull())
            if (b.elementType == T.GROUP) for (r in b.children) if (r is CakeReferenceElement && CakeScopes.previous(r).elementType == T.LT) path(r)
        }
        val found = refs.flatMap { CakeScopes.resolve(it) }.filter(::isType) + listOfNotNull(if (t.kind == T.VARIANT) enclosingType(t) else null)
        CachedValueProvider.Result.create(found.filter { it !== t }.distinct(), PsiModificationTracker.MODIFICATION_COUNT)
    }

    /** x$m の m を、型検査で分かった x の型から探す。型が分からなければ null */
    private fun typed(e: CakeReferenceElement, at: PsiElement, name: String): Found? {
        val file = e.containingFile as CakeFile
        val owners = uses(file)[at.textRange.startOffset to name] ?: return null
        val member = name.substringAfterLast('$')
        val found = owners.map { chain -> chain.firstNotNullOfOrNull { o -> owned(file, o, member).ifEmpty { null } }.orEmpty() }
        val targets = found.flatten().distinct()
        return Found(targets, targets.size < 2 || found.all { it.isNotEmpty() } && targets.drop(1).all { it in family(targets[0]) })
    }

    private fun owned(file: CakeFile, o: CakeCheck.Owner, name: String): List<CakeNamed> {
        val pos = o.pos
        if (pos == null) return CakeScopes.visibleFiles(file).flatMap { CakeScopes.declared(it) }
            .filter { it.kind == T.NAMESPACE_DECLARATION && it.name == o.name }.flatMap(CakeScopes::membersOf).filter { it.name == name }
        val f = CakeScopes.visibleFiles(file).firstOrNull { it.name == pos.file.replace('\\', '/').substringAfterLast('/') } ?: return emptyList()
        val type = offset(f.text, pos.line, pos.col)?.let { f.findElementAt(it) }?.let { generateSequence(it) { x -> x.parent }.firstOrNull(::isType) } as CakeNamed? ?: return emptyList()
        return members(type).filter { it.name == name }
    }

    private fun offset(text: String, line: Int, column: Int): Int? {
        var at = 0
        repeat(line - 1) { at = text.indexOf('\n', at).also { if (it < 0) return null } + 1 }
        return at + column - 1
    }

    /** [名前: 値] と、T[名前: パターン] の名前 */
    private fun copied(e: CakeReferenceElement, name: String): Found? {
        val group = e.parent
        typed(e, group, CakeScopes.copyPath(e)!!)?.let { return it }
        val owner = CakeScopes.previous(group) as? CakeReferenceElement ?: return null
        if (CakeScopes.previous(e).elementType == T.DOLLAR) return null
        val f = resolve(owner)
        return if (f.targets.any(::isType)) Found(f.targets.filter(::isType).flatMap { lookup(it, name) }.distinct(), f.sure) else null
    }

    /** ファイルの中で、メンバーを使っている所（$ か [ の位置と、名前）→ 左の値の型 */
    private fun uses(file: CakeFile): Map<Pair<Int, String>, List<List<CakeCheck.Owner>>> = CachedValuesManager.getCachedValue(file) {
        val text = file.text
        val found = HashMap<Pair<Int, String>, List<List<CakeCheck.Owner>>>()
        try {
            val s = CakeProblems.source(file, text)
            val us = s?.let { CakeCheck.uses(it.text, it.name, it.dir, it.unsaved) }.orEmpty()
            for (u in us) offset(text, u.line, u.column)?.let { found[it to u.name] = u.owners }
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (_: StackOverflowError) { // 深すぎる式
        } catch (e: Exception) {
            logger<CakeMembers>().warn("Cake の型を調べられませんでした: ${file.name}", e)
        }
        CachedValueProvider.Result.create(found, PsiModificationTracker.MODIFICATION_COUNT)
    }

    // ---------- 一緒に名前を変えるもの ----------

    /** n を宣言した型か namespace。ほかの所の宣言なら null */
    fun owner(n: CakeNamed): CakeNamed? {
        var p = n.parent
        while (p.elementType == T.GROUP || p.elementType == T.BLOCK || p.elementType == T.IMPLEMENTATION) p = p.parent
        return (p as? CakeNamed)?.takeIf { isType(it) || it.kind == T.NAMESPACE_DECLARATION }
    }

    /** file と、file を読み込むファイル（プロジェクトのものと、エディタで開いているもの）、それらが読み込むファイル */
    fun scope(file: CakeFile): List<CakeFile> = CachedValuesManager.getCachedValue(file) {
        val project = file.project
        val own = if (DumbService.isDumb(project)) emptyList() else FileTypeIndex.getFiles(CakeFileType, GlobalSearchScope.projectScope(project))
        val users = (own + FileEditorManager.getInstance(project).openFiles).distinct().filter { it.isValid }
            .mapNotNull { PsiManager.getInstance(project).findFile(it) as? CakeFile }.filter { it != file && file in CakeScopes.visibleFiles(it) }
        CachedValueProvider.Result.create((CakeScopes.visibleFiles(file) + users.flatMap { CakeScopes.visibleFiles(it) }).distinct(), PsiModificationTracker.MODIFICATION_COUNT, opened(project))
    }

    /** n と同じ名前でなければならない宣言: オーバーロード、型と同じ名前の namespace、trait や親のメンバーの実装と上書き */
    fun family(n: CakeNamed): Set<CakeNamed> = CachedValuesManager.getCachedValue(n) {
        CachedValueProvider.Result.create(findFamily(n), PsiModificationTracker.MODIFICATION_COUNT, opened(n.project))
    }

    /** 開いているファイルが変わると変わる */
    private fun opened(project: Project) = ModificationTracker { FileEditorManager.getInstance(project).openFiles.contentHashCode().toLong() }

    private fun findFamily(n: CakeNamed): Set<CakeNamed> {
        val name = n.name ?: return setOf(n)
        if (n.kind == T.BINDING) { // [| n x n |] のように、同じ名前を 2 回書いたものも
            val top = generateSequence(n.parent) { it.parent }.takeWhile { it.elementType == T.GROUP }.lastOrNull() ?: return setOf(n)
            return linkedSetOf(n).also { it += PsiTreeUtil.findChildrenOfType(top, CakeNamed::class.java).filter { b -> b.kind == T.BINDING && b.name == name } }
        }
        val owner = owner(n)
        if (isType(n) || n.kind == T.NAMESPACE_DECLARATION) { if (n.kind != T.VARIANT) return linkedSetOf(n).also { it += bundle(n) } }
        if (owner == null) return linkedSetOf(n).also { it += CakeScopes.declared(n.parent).filter { d -> d.name == name && d.kind == n.kind } }
        val found = linkedSetOf(n).also { it += members(owner).filter { m -> m.name == name } }
        // 型ごとの、name という名前のメンバー
        val types = scope(n.containingFile as CakeFile).flatMap { typesIn(it) }.associateWith { t -> members(t).filter { it.name == name } }
        // 型とその親、trait にある同じ名前のメンバーは、同じもの（親のメソッドで trait を実装することもある）
        val same = types.map { (t, own) -> own + ancestors(t).flatMap { types[it].orEmpty() } }.filter { it.size > 1 }
        do {
            val size = found.size
            for (ms in same) if (ms.any { it in found }) found += ms
        } while (found.size > size)
        return found
    }

    private fun ancestors(t: CakeNamed): Set<CakeNamed> {
        val found = LinkedHashSet<CakeNamed>()
        fun visit(x: CakeNamed) { for (s in supers(x)) if (found.add(s)) visit(s) }
        visit(t)
        return found - t
    }

    private fun typesIn(f: CakeFile): List<CakeNamed> = CachedValuesManager.getCachedValue(f) {
        CachedValueProvider.Result.create(PsiTreeUtil.findChildrenOfType(f, CakeNamed::class.java).filter(::isType), f)
    }

    /** 名前を変えたときに、同じ名前になってはいけないメンバー */
    fun rivals(n: CakeNamed, name: String): List<CakeNamed> {
        val types = family(n).mapNotNull(::owner).toSet()
        val below = scope(n.containingFile as CakeFile).flatMap { typesIn(it) }.filter { t -> ancestors(t).any { it in types } }
        return (types + below).flatMap { if (isType(it)) lookup(it, name) else members(it).filter { m -> m.name == name } }.distinct()
    }

    /** 宣言 family を使っている所と、型が分かっているか */
    fun usages(family: Set<CakeNamed>): List<Pair<CakeReferenceElement, Found>> {
        val first = family.first()
        val name = first.name ?: return emptyList()
        val file = first.containingFile as CakeFile
        return (if (first.useScope is LocalSearchScope) listOf(file) else scope(file)).filter { !inLibrary(it) }.flatMap { f ->
            if (name !in f.text) emptyList()
            else PsiTreeUtil.findChildrenOfType(f, CakeReferenceElement::class.java).filter { it.text == name }
                .map { it to resolve(it) }.filter { (_, r) -> r.targets.any { it in family } }
        }
    }

    fun inLibrary(f: CakeFile): Boolean = f.originalFile.virtualFile?.let { it.fileSystem.protocol == "jar" } == true
}
