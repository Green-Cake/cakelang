package org.crpth.cake

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlin.io.path.deleteExisting

/** file.cake から使う、java.nio.file.Files の可変長引数のメソッド（Cake からは直接呼べない）。throws が付いているので Result になる */
object FileOps {
    @JvmStatic @Throws(IOException::class) fun makeTemp(): Path = Files.createTempDirectory("cake")
    @JvmStatic @Throws(IOException::class) fun modified(p: Path): Long = Files.getLastModifiedTime(p).toMillis()
    @JvmStatic @Throws(IOException::class) fun write(p: Path, s: String): Path = Files.writeString(p, s)
    @JvmStatic @Throws(IOException::class) fun append(p: Path, s: String): Path = Files.writeString(p, s, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
    @JvmStatic @Throws(IOException::class) fun copy(from: Path, to: Path): Path = Files.copy(from, to)
    @JvmStatic @Throws(IOException::class) fun move(from: Path, to: Path): Path = Files.move(from, to)
    @JvmStatic @Throws(IOException::class) fun makeDirs(p: Path): Path = Files.createDirectories(p)

    /** 中のもの。名前の順 */
    @JvmStatic @Throws(IOException::class) fun list(p: Path): List<Path> = Files.list(p).use { s -> s.toList() }.sorted()

    /** p 自身と、中のすべて。フォルダーは、その中身より先。リンクの先はたどらない */
    @JvmStatic @Throws(IOException::class) fun tree(p: Path): List<Path> = try {
        Files.walk(p).use { s -> s.toList() }.sorted()
    } catch (e: java.io.UncheckedIOException) { throw e.cause!! }

    @JvmStatic @Throws(IOException::class) fun deleteAll(p: Path) { Files.walk(p).use { s -> s.toList() }.asReversed().forEach { it.deleteExisting() } }
}
