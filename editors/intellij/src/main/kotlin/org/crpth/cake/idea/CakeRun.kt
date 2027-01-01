package org.crpth.cake.idea

import com.intellij.execution.Executor
import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.actions.LazyRunConfigurationProducer
import com.intellij.execution.configurations.CommandLineState
import com.intellij.execution.configurations.ConfigurationFactory
import com.intellij.execution.configurations.ConfigurationTypeBase
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.LocatableConfigurationBase
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.configurations.LocatableRunConfigurationOptions
import com.intellij.execution.configurations.RunProfileState
import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.execution.configurations.runConfigurationType
import com.intellij.execution.filters.Filter
import com.intellij.execution.filters.OpenFileHyperlinkInfo
import com.intellij.execution.lineMarker.ExecutorAction
import com.intellij.execution.lineMarker.RunLineMarkerContributor
import com.intellij.execution.process.KillableColoredProcessHandler
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.process.ProcessTerminatedListener
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.icons.AllIcons
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.SettingsEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.openapi.util.Ref
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.util.elementType
import com.intellij.util.ui.FormBuilder
import org.crpth.cake.CakeRuntime
import java.io.File
import java.nio.charset.StandardCharsets
import javax.swing.JComponent
import org.crpth.cake.idea.CakeTypes as T

class CakeRunType : ConfigurationTypeBase("CakeRun", "Cake", "Cake のプログラムを実行する", CakeIcons.FILE) {
    val factory = object : ConfigurationFactory(this) {
        override fun getId() = "CakeRun"
        override fun createTemplateConfiguration(project: Project) = CakeRunConfiguration(project, this)
        override fun getOptionsClass() = CakeRunOptions::class.java
    }
    init { addFactory(factory) }
}

class CakeRunOptions : LocatableRunConfigurationOptions() {
    var file by string("")
    var workingDirectory by string("")
}

class CakeRunConfiguration(project: Project, factory: ConfigurationFactory) : LocatableConfigurationBase<CakeRunOptions>(project, factory, "Cake") {
    override fun getOptions() = super.getOptions() as CakeRunOptions
    var file: String
        get() = options.file.orEmpty()
        set(v) { options.file = v }
    /** 空なら、ファイルのあるフォルダー */
    var workingDirectory: String
        get() = options.workingDirectory.orEmpty()
        set(v) { options.workingDirectory = v }

    override fun suggestedName(): String? = file.takeIf { it.isNotEmpty() }?.let { File(it).name }
    override fun getConfigurationEditor(): SettingsEditor<out RunConfiguration> = CakeRunEditor(project)
    override fun checkConfiguration() {
        if (file.isBlank()) throw RuntimeConfigurationError("実行する .cake ファイルを選んでください")
        if (!File(file).isFile) throw RuntimeConfigurationError("ファイルが見つかりません: $file")
    }

    override fun getState(executor: Executor, environment: ExecutionEnvironment): RunProfileState = object : CommandLineState(environment) {
        init { addConsoleFilters(CakeErrorFilter(project, File(file).parentFile)) }
        override fun startProcess(): ProcessHandler = KillableColoredProcessHandler(commandLine()).also { ProcessTerminatedListener.attach(it) }
    }

    /** プラグインに入れた処理系を、IntelliJ に付いている Java で動かす */
    fun commandLine(): GeneralCommandLine {
        val java = File(System.getProperty("java.home"), "bin/java").path
        return GeneralCommandLine(java, "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "-Dstdin.encoding=UTF-8")
            .withParameters("-cp", classPath().joinToString(File.pathSeparator), "org.crpth.cake.MainKt", "run", file)
            .withWorkDirectory(workingDirectory.ifBlank { File(file).parent })
            .withCharset(StandardCharsets.UTF_8)
    }

    /** プラグインのフォルダーの lib/cake.jar と、runtime/ の Kotlin の標準ライブラリ */
    private fun classPath(): List<String> {
        val cake = PathManager.getJarPathForClass(CakeRuntime::class.java)?.let(::File) ?: error("Cake の処理系が見つかりません")
        val runtime = cake.parentFile.resolveSibling("runtime").listFiles().orEmpty()
        check(runtime.isNotEmpty()) { "Kotlin の標準ライブラリが見つかりません: ${cake.parentFile.resolveSibling("runtime")}" }
        return listOf(cake.path) + runtime.map { it.path }
    }
}

class CakeRunEditor(project: Project) : SettingsEditor<CakeRunConfiguration>() {
    private val file = TextFieldWithBrowseButton().apply {
        addBrowseFolderListener(project, FileChooserDescriptorFactory.createSingleFileDescriptor(CakeFileType).withTitle("Cake のファイル"))
    }
    private val directory = TextFieldWithBrowseButton().apply {
        addBrowseFolderListener(project, FileChooserDescriptorFactory.createSingleFolderDescriptor().withTitle("作業フォルダー"))
    }

    override fun resetEditorFrom(c: CakeRunConfiguration) {
        file.text = FileUtil.toSystemDependentName(c.file)
        directory.text = FileUtil.toSystemDependentName(c.workingDirectory)
    }
    override fun applyEditorTo(c: CakeRunConfiguration) {
        c.file = FileUtil.toSystemIndependentName(file.text.trim())
        c.workingDirectory = FileUtil.toSystemIndependentName(directory.text.trim())
    }
    override fun createEditor(): JComponent = FormBuilder.createFormBuilder()
        .addLabeledComponent("ファイル:", file)
        .addLabeledComponent("作業フォルダー:", directory)
        .addTooltip("空なら、ファイルのあるフォルダー")
        .panel
}

class CakeRunProducer : LazyRunConfigurationProducer<CakeRunConfiguration>() {
    override fun getConfigurationFactory() = runConfigurationType<CakeRunType>().factory

    private fun path(context: ConfigurationContext): String? =
        (context.psiLocation?.containingFile as? CakeFile)?.virtualFile?.takeIf { it.isInLocalFileSystem }?.path

    override fun setupConfigurationFromContext(c: CakeRunConfiguration, context: ConfigurationContext, source: Ref<PsiElement>): Boolean {
        c.file = path(context) ?: return false
        c.setGeneratedName()
        return true
    }
    override fun isConfigurationFromContext(c: CakeRunConfiguration, context: ConfigurationContext) = path(context) == c.file
}

/** 宣言だけでないファイルの、最初の実行される文の横に、実行ボタンを出す */
class CakeRunMarker : RunLineMarkerContributor() {
    override fun getInfo(e: PsiElement): Info? {
        if (e.firstChild != null) return null
        val file = e.containingFile as? CakeFile ?: return null
        if (file.virtualFile?.isInLocalFileSystem == false) return null
        val first = generateSequence(file.firstChild) { it.nextSibling }.firstOrNull { it !is PsiWhiteSpace && it !is PsiComment && it.elementType !in DECLARATIONS } ?: return null
        if (e.textRange.startOffset != first.textRange.startOffset) return null
        return Info(AllIcons.RunConfigurations.TestState.Run, ExecutorAction.getActions()) { "実行: ${file.name}" }
    }

    private companion object {
        val DECLARATIONS = setOf(T.DECLARATION, T.PATTERN_DECLARATION, T.NAMESPACE_DECLARATION, T.USE_STATEMENT, T.SEMICOLON)
    }
}

/** 出力の「main.cake:3:5」を、その場所へのリンクにする */
class CakeErrorFilter(private val project: Project, private val dir: File?) : Filter {
    override fun applyFilter(line: String, entireLength: Int): Filter.Result? {
        val start = entireLength - line.length
        val items = PLACE.findAll(line).mapNotNull { m ->
            val (path, row, column) = m.destructured
            val f = File(path).let { if (it.isAbsolute) it else File(dir, path) }
            val v = LocalFileSystem.getInstance().findFileByIoFile(f) ?: return@mapNotNull null
            Filter.ResultItem(start + m.range.first, start + m.range.last + 1, OpenFileHyperlinkInfo(project, v, row.toInt() - 1, column.toInt() - 1))
        }.toList()
        return if (items.isEmpty()) null else Filter.Result(items)
    }

    private companion object {
        val PLACE = Regex("""((?:[A-Za-z]:)?[^\s:<>"|?*]+\.cake):(\d+):(\d+)""")
    }
}
