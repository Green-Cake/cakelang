package org.crpth.cake.idea

import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementResolveResult
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiPolyVariantReferenceBase
import com.intellij.psi.PsiReferenceBase
import com.intellij.psi.ResolveResult
import com.intellij.psi.impl.source.resolve.ResolveCache
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import org.crpth.cake.CakeLibrary
import org.crpth.cake.idea.CakeTypes as T

class CakeReference(element: CakeReferenceElement) : PsiPolyVariantReferenceBase<CakeReferenceElement>(element, TextRange(0, element.textLength)) {
    override fun multiResolve(incompleteCode: Boolean): Array<ResolveResult> =
        ResolveCache.getInstance(element.project).resolveWithCaching(this, RESOLVER, false, incompleteCode)

    /** オーバーロードのように、一緒に名前を変えるものなら、その 1 つ目 */
    override fun resolve(): PsiElement? {
        val found = multiResolve(false).mapNotNull { it.element as? CakeNamed }
        return found.firstOrNull()?.takeIf { f -> found.size == 1 || found.all { it in CakeMembers.family(f) } }
    }

    /** trait のメンバーなら、実装を使っている所も */
    override fun isReferenceTo(e: PsiElement): Boolean =
        e is CakeNamed && e.name == element.text && multiResolve(false).mapNotNull { it.element as? CakeNamed }.let { r -> r.isNotEmpty() && (e in r || r.any { it in CakeMembers.family(e) }) }

    override fun handleElementRename(newElementName: String): PsiElement {
        rename(element.firstChild, newElementName)
        return element
    }

    private companion object {
        val RESOLVER = ResolveCache.PolyVariantResolver<CakeReference> { r, _ ->
            CakeMembers.resolve(r.element).targets.map { PsiElementResolveResult(it) }.toTypedArray()
        }
    }
}

class CakeUseReference(use: CakeUse) : PsiReferenceBase<CakeUse>(use, use.pathElement!!.textRangeInParent.let { r -> TextRange(r.startOffset + 1, maxOf(r.startOffset + 1, r.startOffset + 1 + use.path!!.length)) }, true) {
    override fun resolve(): PsiElement? = CakeScopes.usedFile(element)

    /** ファイルの名前を変えたら、`lib/a` の a を変える */
    override fun handleElementRename(newElementName: String): PsiElement {
        val path = element.path!!
        val name = if (path.endsWith(".cake")) newElementName else newElementName.removeSuffix(".cake")
        rename(element.pathElement!!, "`" + path.substring(0, path.lastIndexOf('/') + 1) + name + "`")
        return element
    }
}

/** 名前がどの宣言を指すかを、名前だけで（型は見ずに）探す。型も見るのは CakeMembers */
object CakeScopes {
    /** 書かなくても読み込まれるもの */
    private val AUTOMATIC = listOf("prelude.cake", "list.cake", "dict.cake", "boxing.cake", "operators.cake")

    enum class Position { PLAIN, MEMBER, QUALIFIED, COPY }

    fun previous(e: PsiElement): PsiElement? = PsiTreeUtil.skipWhitespacesAndCommentsBackward(e)

    fun next(e: PsiElement): PsiElement? = PsiTreeUtil.skipWhitespacesAndCommentsForward(e)

    fun position(e: PsiElement): Position = when {
        copyPath(e) != null -> Position.COPY
        previous(e).elementType == T.DOLLAR -> Position.MEMBER
        previous(e).elementType == T.DOT -> Position.QUALIFIED
        else -> Position.PLAIN
    }

    /** [look$bins: 5] の look なら look、bins なら look$bins。コピーの名前でなければ null */
    fun copyPath(e: PsiElement): String? {
        if (e.parent.elementType != T.GROUP || e.parent.firstChild.elementType != T.LBRACKET) return null
        var end: PsiElement? = e
        while (next(end!!).elementType == T.DOLLAR) end = next(next(end)!!) as? CakeReferenceElement ?: return null
        if (next(end).elementType != T.COLON) return null
        var path = e.text
        var start = e
        while (previous(start).elementType == T.DOLLAR) { start = previous(previous(start)!!) as? CakeReferenceElement ?: return null; path = start.text + "$" + path }
        return path.takeIf { previous(start).let { it === e.parent.firstChild || it.elementType == T.COMMA } }
    }

    fun resolve(e: CakeReferenceElement): List<CakeNamed> {
        val name = e.text
        // f@T! の T! は型引数で、T という型ではない。map! は、いちばん外側の名前
        if (e.nextSibling?.text == "!" && position(e) == Position.PLAIN)
            return if (name[0].isUpperCase()) emptyList() else visibleFiles(e.containingFile as CakeFile).flatMap(::declared).filter { it.name == name }
        return when (position(e)) {
            Position.PLAIN -> plain(e).firstOrNull { it.name == name }?.let { first ->
                // オーバーロードと、型と同じ名前の namespace は、並べて出す
                val scope = first.parent
                scope.children.filterIsInstance<CakeNamed>().filter { it.name == name && (it.kind == first.kind || it.kind == T.NAMESPACE_DECLARATION) }.ifEmpty { listOf(first) }
            }.orEmpty()
            Position.QUALIFIED -> qualified(e).filter { it.name == name }.ifEmpty { everyMember(e, name) }
            Position.MEMBER -> receiver(e).filter { it.name == name }.ifEmpty { everyMember(e, name) }
            Position.COPY -> everyMember(e, name).filter { it.kind == T.FIELD }
        }
    }

    private fun everyMember(e: PsiElement, name: String) = members(e.containingFile as CakeFile).filter { it.name == name }.toList()

    /** その場所で、$ や . を付けずに使える宣言。内側のものから順に */
    fun plain(place: PsiElement): Sequence<CakeNamed> = sequence {
        var child = place
        var scope: PsiElement? = place.parent
        while (scope != null) {
            when {
                scope is CakeFile -> { yieldAll(ordered(scope, child)); break }
                scope.elementType == T.BLOCK -> yieldAll(ordered(scope, child))
                scope.elementType == T.ARM -> yieldAll(bindings(scope))
                scope is CakeDeclaration -> yieldAll(scope.fields)
                scope is CakeNamed && scope.kind == T.VARIANT -> yieldAll(membersOf(scope).filter { it.kind == T.FIELD })
            }
            // 型の本体と、同じ名前の namespace は、同じ 1 つの場所
            if (scope is CakeNamed && (scope is CakeDeclaration && scope.isType || scope.kind == T.NAMESPACE_DECLARATION))
                for (other in same(scope)) if (other !== scope) yieldAll(membersOf(other))
            child = scope
            scope = scope.parent
        }
        for (f in visibleFiles(place.containingFile as CakeFile).drop(1)) yieldAll(declared(f))
    }

    /** n と同じ所で宣言した、同じ名前の型と namespace */
    private fun same(n: CakeNamed): List<CakeNamed> = declared(n.parent).filter { it.name == n.name }

    /** 前で宣言したものを、近い順に。その後に、下で宣言したもの */
    private fun ordered(scope: PsiElement, from: PsiElement): List<CakeNamed> {
        val (before, after) = declared(scope).partition { it.textOffset <= from.textRange.startOffset }
        return before.reversed() + after
    }

    /** ブロックやファイルの直下で宣言した名前 */
    fun declared(scope: PsiElement): List<CakeNamed> = scope.children.flatMap { c ->
        when {
            c is CakeNamed -> listOf(c)
            c.elementType == T.PATTERN_DECLARATION || c.elementType == T.GROUP -> bindings(c)
            else -> emptyList()
        }
    }

    /** パターンで受け取る名前。関数の中までは見ない */
    private fun bindings(e: PsiElement): List<CakeNamed> = e.children.flatMap { c ->
        when {
            c is CakeNamed && c.kind == T.BINDING -> listOf(c)
            c.elementType == T.GROUP -> bindings(c)
            else -> emptyList()
        }
    }

    /** T.m の T が指す宣言のメンバー */
    fun qualified(e: PsiElement): List<CakeNamed> {
        val dot = previous(e) ?: return emptyList()
        val owner = previous(dot) as? CakeReferenceElement ?: return emptyList()
        return resolve(owner).flatMap(::membersOf)
    }

    /** self$m と $m なら、囲んでいる型のメンバー。ほかの値の型は分からない */
    fun receiver(e: PsiElement): List<CakeNamed> {
        val dollar = previous(e) ?: return emptyList()
        val left = dollar.prevSibling
        if (left != null && left.elementType != T.SELF && (left is CakeReferenceElement || left.elementType == T.GROUP || left.elementType == T.BLOCK || left.elementType == T.STRING || left.elementType == T.NUMBER)) return emptyList()
        return generateSequence(e.parent) { it.parent }.filter { it is CakeDeclaration && it.isType || it.elementType == T.NAMESPACE_DECLARATION }
            .firstOrNull()?.let { membersOf(it as CakeNamed) }.orEmpty()
    }

    /** 型や namespace の中で宣言した名前 */
    fun membersOf(owner: CakeNamed): List<CakeNamed> {
        val own = if (owner is CakeDeclaration) { if (owner.isType) owner.fields + owner.children.filter { it.elementType == T.BLOCK }.flatMap(::inBody) else emptyList() }
        else owner.children.filter { it.elementType == T.BLOCK || it.elementType == T.GROUP }.flatMap(::inBody)
        return own
    }

    private fun inBody(block: PsiElement): List<CakeNamed> = block.children.flatMap { c ->
        when {
            c is CakeNamed -> listOf(c)
            c.elementType == T.IMPLEMENTATION -> c.children.filter { it.elementType == T.BLOCK }.flatMap(::inBody)
            else -> emptyList()
        }
    }

    /** 使えるファイルの、すべての型と namespace のメンバー */
    fun members(file: CakeFile): Sequence<CakeNamed> = visibleFiles(file).asSequence().flatMap { membersIn(it) }

    private fun membersIn(file: CakeFile): List<CakeNamed> = CachedValuesManager.getCachedValue(file) {
        val found = ArrayList<CakeNamed>()
        fun visit(n: CakeNamed) { for (m in membersOf(n)) { found += m; if (m.kind != T.FIELD) visit(m) } }
        PsiTreeUtil.findChildrenOfType(file, CakeNamed::class.java).filter { it is CakeDeclaration && it.isType || it.kind == T.NAMESPACE_DECLARATION }.forEach(::visit)
        CachedValueProvider.Result.create(found.distinct(), file)
    }

    /** そのファイル、use したファイル、標準ライブラリの、いつも読み込まれるもの */
    fun visibleFiles(file: CakeFile): List<CakeFile> = CachedValuesManager.getCachedValue(file) {
        val found = LinkedHashSet<CakeFile>()
        fun visit(f: CakeFile) { if (found.add(f)) PsiTreeUtil.findChildrenOfType(f, CakeUse::class.java).forEach { u -> usedFile(u)?.let(::visit) } }
        visit(file)
        for (n in AUTOMATIC) library(n)?.let { psi(file, it) }?.let(::visit)
        CachedValueProvider.Result.create(found.toList(), PsiModificationTracker.MODIFICATION_COUNT, VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS)
    }

    /** use `パス` が指すファイル。探す順は処理系と同じ（標準ライブラリが先）*/
    fun usedFile(use: CakeUse): CakeFile? {
        val path = use.path?.takeIf { it.isNotEmpty() } ?: return null
        CakeLibrary.find(path)?.let { return library(it)?.let { f -> psi(use, f) } }
        val here = use.containingFile.originalFile.virtualFile?.parent ?: return null
        val name = if (path.endsWith(".cake")) path else "$path.cake"
        val target = here.findFileByRelativePath(name) ?: runCatching { java.io.File(name) }.getOrNull()?.takeIf { it.isAbsolute }?.let { LocalFileSystem.getInstance().findFileByIoFile(it) }
        return target?.let { psi(use, it) }
    }

    private fun library(name: String): VirtualFile? = CakeLibrary::class.java.getResource("/$name")?.let(VfsUtil::findFileByURL)
    private fun psi(at: PsiElement, f: VirtualFile) = PsiManager.getInstance(at.project).findFile(f) as? CakeFile
}
