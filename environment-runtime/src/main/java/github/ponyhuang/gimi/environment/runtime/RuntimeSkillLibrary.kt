package github.ponyhuang.gimi.environment.runtime

import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryFailure
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryFailure.Reason
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 持久技能目录也是 Linux 写入入口。ZIP 仅用于导入、跨进程读取与会话快照。 */
internal class RuntimeSkillLibrary(private val root: File) {
    @Synchronized
    fun contains(name: String): Boolean = skillDirectory(name).exists()

    @Synchronized
    fun install(name: String, input: InputStream, allowReplace: Boolean) {
        val directory = skillDirectory(name)
        requireReplacePermission(directory, allowReplace)
        Files.createDirectories(root.toPath())
        val staged = Files.createTempDirectory(root.toPath(), ".install-").toFile()
        try {
            RuntimeFileExchange.extractSkill(input, staged)
            require(!File(staged, DISABLED).exists()) { "Reserved skill entry" }
            requireReplacePermission(directory, allowReplace)
            if (isDisabled(directory)) File(staged, DISABLED).createNewFile()
            publish(directory, staged)
        } finally {
            deleteTree(staged)
        }
    }

    @Synchronized
    fun copyCatalog(output: OutputStream) {
        ZipOutputStream(output).use { catalog ->
            root.list().orEmpty().map { it.removePrefix(PREVIOUS_PREFIX) }
                .filter(::validName).distinct().sorted().forEach { name ->
                    if (Files.isSymbolicLink(File(root, name).toPath())) return@forEach
                    val directory = skillDirectory(name)
                    val manifest = File(directory, MANIFEST)
                    if (!Files.isRegularFile(manifest.toPath(), NOFOLLOW_LINKS) ||
                        manifest.length() > RuntimeFileExchange.LIMIT
                    ) return@forEach
                    catalog.putNextEntry(ZipEntry("$name/$MANIFEST"))
                    Files.newInputStream(manifest.toPath(), NOFOLLOW_LINKS).use {
                        RuntimeFileExchange.copyBounded(it, catalog)
                    }
                    catalog.closeEntry()
                    if (isDisabled(directory)) {
                        catalog.putNextEntry(ZipEntry("$name/$DISABLED"))
                        catalog.closeEntry()
                    }
                }
        }
    }

    @Synchronized
    fun copyEnabledArchive(name: String, output: OutputStream) {
        val directory = installedSkillDirectory(name)
        if (isDisabled(directory)) throw SkillLibraryFailure(Reason.Disabled)
        ZipOutputStream(output).use { archive ->
            var total = 0L
            var count = 0
            val base = directory.toPath()
            Files.walk(base).use { paths ->
                // 按相对路径排序生成同一版本的快照，文件链接和特殊文件不可进入技能归档。
                paths.filter { it != base && (!Files.isDirectory(it, NOFOLLOW_LINKS) ||
                    Files.newDirectoryStream(it).use { children -> !children.iterator().hasNext() }) }
                    .limit(RuntimeFileExchange.SKILL_ENTRY_LIMIT.toLong() + 1)
                    .sorted()
                    .forEach { path ->
                        require(++count <= RuntimeFileExchange.SKILL_ENTRY_LIMIT)
                        val relative = base.relativize(path).joinToString("/")
                        require('\\' !in relative)
                        val isDirectory = Files.isDirectory(path, NOFOLLOW_LINKS)
                        require(isDirectory || Files.isRegularFile(path, NOFOLLOW_LINKS))
                        archive.putNextEntry(ZipEntry(if (isDirectory) "$relative/" else relative).apply { time = 0L })
                        if (!isDirectory) {
                            Files.newInputStream(path, NOFOLLOW_LINKS).use {
                                total += RuntimeFileExchange.copyBounded(it, archive, RuntimeFileExchange.LIMIT - total)
                            }
                        }
                        archive.closeEntry()
                    }
            }
        }
    }

    @Synchronized
    fun setEnabled(name: String, enabled: Boolean) {
        val marker = file(installedSkillDirectory(name), DISABLED)
        if (enabled) Files.deleteIfExists(marker.toPath()) else marker.createNewFile()
    }

    @Synchronized
    fun remove(name: String) {
        val directory = skillDirectory(name)
        if (!directory.exists()) return
        deleteTree(backup(name))
        // 先移出可见目录，再清理内容，避免读取到删除了一半的技能。
        val removed = File(root, ".removed-${UUID.randomUUID()}")
        Files.move(directory.toPath(), removed.toPath(), ATOMIC_MOVE)
        deleteTree(removed)
    }

    private fun installedSkillDirectory(name: String): File = skillDirectory(name).also { directory ->
        if (!Files.isRegularFile(File(directory, MANIFEST).toPath(), NOFOLLOW_LINKS)) {
            throw SkillLibraryFailure(Reason.NotInstalled)
        }
    }

    private fun publish(directory: File, staged: File) {
        val previous = backup(directory.name)
        deleteTree(previous)
        if (directory.exists()) Files.move(directory.toPath(), previous.toPath(), ATOMIC_MOVE)
        try {
            Files.move(staged.toPath(), directory.toPath(), ATOMIC_MOVE)
        } finally {
            // 安装中断后若尚未发布新目录，下一次读取会恢复旧目录。
            if (!directory.exists() && previous.exists()) Files.move(previous.toPath(), directory.toPath(), ATOMIC_MOVE)
        }
        try {
            deleteTree(previous)
        } catch (_: IOException) {
            // 新目录已发布。残留备份由下次修改回收。
        }
    }

    private fun requireReplacePermission(directory: File, allowReplace: Boolean) {
        if (directory.exists() && !allowReplace) throw SkillLibraryFailure(Reason.ReplacementNotAllowed)
    }

    private fun skillDirectory(name: String): File {
        require(validName(name))
        val directory = file(root, name)
        val previous = backup(name)
        if (!directory.exists() && previous.exists()) Files.move(previous.toPath(), directory.toPath(), ATOMIC_MOVE)
        return directory
    }

    private fun backup(name: String): File = file(root, "$PREVIOUS_PREFIX$name")

    private fun isDisabled(directory: File): Boolean =
        Files.exists(File(directory, DISABLED).toPath(), NOFOLLOW_LINKS)

    private fun file(parent: File, name: String): File = File(parent, name).also {
        require(!Files.isSymbolicLink(it.toPath()))
    }

    private fun deleteTree(root: File) {
        if (!Files.exists(root.toPath(), NOFOLLOW_LINKS)) return
        Files.walk(root.toPath()).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private companion object {
        const val MANIFEST = "SKILL.md"
        const val DISABLED = ".disabled"
        const val PREVIOUS_PREFIX = ".previous-"
        val SKILL_NAME = Regex("[a-z0-9](?:[a-z0-9-]{0,62}[a-z0-9])?")

        fun validName(name: String) = SKILL_NAME.matches(name) && "--" !in name
    }
}
