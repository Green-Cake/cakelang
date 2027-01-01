package org.crpth.cake.idea

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.ExternalAnnotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.util.PsiTreeUtil
import org.crpth.cake.compile.CakeCheck
import java.io.File

/** 処理系の構文解析と型検査で見つかった問題を、エディタに出す。プログラムは実行しない */
class CakeProblems : ExternalAnnotator<CakeProblems.Source, List<CakeCheck.Problem>>() {
    class Source(val text: String, val name: String, val dir: File, val unsaved: Map<String, String>)

    override fun collectInformation(file: PsiFile): Source? {
        return source(file, file.text)
    }

    companion object {
        /** file の中身が text だとして調べるためのもの。ディスクにないファイルなら null */
        fun source(file: PsiFile, text: String): Source? {
            val f = file.originalFile.virtualFile ?: return null
            val dir = f.parent?.takeIf { f.isInLocalFileSystem } ?: return null
            val documents = FileDocumentManager.getInstance()
            val unsaved = documents.unsavedDocuments.mapNotNull { d ->
                documents.getFile(d)?.takeIf { it.extension == "cake" && it.isInLocalFileSystem && it != f }?.let { File(it.path).canonicalPath to d.text }
            }.toMap()
            return Source(text, f.name, File(dir.path), unsaved)
        }
    }

    // 構文木に括弧の過不足があっても調べる（既定では、エラーがあると呼ばれない）
    override fun collectInformation(file: PsiFile, editor: Editor, hasErrors: Boolean) = collectInformation(file)

    override fun doAnnotate(s: Source): List<CakeCheck.Problem> = try {
        CakeCheck.check(s.text, s.name, s.dir, s.unsaved)
    } catch (e: ProcessCanceledException) {
        throw e
    } catch (_: StackOverflowError) {
        emptyList() // 深すぎる式
    } catch (e: Exception) {
        logger<CakeProblems>().warn("Cake の検査に失敗しました: ${s.name}", e)
        emptyList()
    }

    override fun apply(file: PsiFile, problems: List<CakeCheck.Problem>, holder: AnnotationHolder) {
        val document = PsiDocumentManager.getInstance(file.project).getDocument(file) ?: return
        for (p in problems) {
            val here = p.file == file.originalFile.virtualFile?.name
            // use した先のエラーは、このファイルの use の行に出す
            val range = (if (here) range(file, document, p.line, p.column) else use(file, p.file)) ?: continue
            val message = if (here) p.message else "${p.file}:${p.line}:${p.column}: ${p.message}"
            holder.newAnnotation(if (p.warning) HighlightSeverity.WARNING else HighlightSeverity.ERROR, message).range(range).create()
        }
    }

    private fun use(file: PsiFile, target: String): TextRange? {
        val uses = PsiTreeUtil.findChildrenOfType(file, CakeUse::class.java).filter { it.path != null }
        val name = target.substringAfterLast('/').removeSuffix(".cake")
        return (uses.firstOrNull { it.path!!.substringAfterLast('/').removeSuffix(".cake") == name } ?: uses.firstOrNull())?.textRange
    }

    /** 1 から数える行と桁にある字句。行の終わりを指していれば、その前の 1 文字 */
    private fun range(file: PsiFile, document: Document, line: Int, column: Int): TextRange? {
        if (document.textLength == 0) return null
        if (line < 1 || line > document.lineCount) return TextRange(0, document.getLineEndOffset(0))
        val end = document.getLineEndOffset(line - 1)
        val at = minOf(document.getLineStartOffset(line - 1) + column - 1, end)
        val leaf = file.findElementAt(at)
        if (leaf != null && leaf !is PsiWhiteSpace) return TextRange(at, leaf.textRange.endOffset).intersection(TextRange(at, maxOf(end, at)))?.takeIf { !it.isEmpty } ?: leaf.textRange
        return if (at > 0) TextRange(at - 1, at) else TextRange(0, 1)
    }
}
