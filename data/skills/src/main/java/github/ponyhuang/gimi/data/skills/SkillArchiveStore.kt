package github.ponyhuang.gimi.data.skills

import com.google.adk.kt.skills.NewFileSystemSource
import github.ponyhuang.gimi.domain.skills.model.PreparedSkillImport
import github.ponyhuang.gimi.domain.skills.model.SkillImportFailure
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class SkillArchiveStore(
    private val stagingRoot: File,
    private val limits: SkillArchiveLimits = SkillArchiveLimits(),
    // 技能目录由运行组件从 Agent 可写的 Linux 目录导出，必须设置独立的总量上限。
    private val catalogLimits: SkillArchiveLimits = DEFAULT_CATALOG_LIMITS,
) {
    private val mutex = Mutex()

    init {
        if (stagingRoot.exists()) stagingRoot.deleteRecursively()
        stagingRoot.mkdirs()
    }

    suspend fun prepare(input: InputStream, directory: String? = null): PreparedSkillImport = mutex.withLock {
        val id = UUID.randomUUID().toString()
        val pendingRoot = File(stagingRoot, id)
        pendingRoot.mkdirs()
        try {
            extract(input, pendingRoot)
            if (directory != null) selectDirectory(pendingRoot, directory)
            val children = pendingRoot.listFiles().orEmpty().filter { it.isDirectory }
            if (children.size != 1 || pendingRoot.listFiles().orEmpty().size != 1) {
                fail(
                    SkillImportFailure.Reason.InvalidStructure,
                    "The archive must contain exactly one top-level skill directory.",
                )
            }
            val skillDirectory = children.single()
            val source = NewFileSystemSource(pendingRoot.absolutePath)
            val frontmatters = source.listFrontmatters().getOrElse {
                fail(
                    SkillImportFailure.Reason.InvalidManifest,
                    it.message ?: "The SKILL.md file is invalid.",
                    it,
                )
            }
            if (frontmatters.size != 1) {
                fail(
                    SkillImportFailure.Reason.InvalidManifest,
                    "The archive must contain exactly one valid SKILL.md.",
                )
            }
            val frontmatter = frontmatters.single()
            if (frontmatter.name != skillDirectory.name) {
                fail(
                    SkillImportFailure.Reason.InvalidManifest,
                    "The skill name must match its directory name.",
                )
            }
            PreparedSkillImport(
                id = id,
                name = frontmatter.name,
                description = frontmatter.description,
                replacesExisting = false,
            )
        } catch (cancelled: CancellationException) {
            pendingRoot.deleteRecursively()
            throw cancelled
        } catch (failure: SkillImportFailure) {
            pendingRoot.deleteRecursively()
            throw failure
        } catch (error: ZipException) {
            pendingRoot.deleteRecursively()
            fail(SkillImportFailure.Reason.InvalidStructure, "The ZIP archive is invalid.", error)
        } catch (error: IOException) {
            pendingRoot.deleteRecursively()
            fail(SkillImportFailure.Reason.StorageFailure, "The skill archive could not be read.", error)
        } catch (error: IllegalArgumentException) {
            pendingRoot.deleteRecursively()
            fail(SkillImportFailure.Reason.InvalidManifest, "The SKILL.md file is invalid.", error)
        }
    }

    suspend fun commit(preparedId: String, install: suspend (String, File) -> Unit) = mutex.withLock {
        val pendingRoot = preparedRoot(preparedId)
        val skillDirectory = pendingRoot.listFiles().orEmpty().singleOrNull { it.isDirectory }
            ?: fail(
                SkillImportFailure.Reason.PreparedImportNotFound,
                "The prepared skill import no longer exists.",
            )
        val normalized = File.createTempFile("normalized-", ".zip", stagingRoot)
        try {
            // 只提交已验证的目标目录，保留相对路径与空目录，排除仓库归档中的其他内容。
            ZipOutputStream(normalized.outputStream().buffered()).use { zip ->
                skillDirectory.walkTopDown().drop(1).filter { it.isFile || it.list().orEmpty().isEmpty() }
                    .sortedBy { it.relativeTo(skillDirectory).invariantSeparatorsPath }.forEach { file ->
                    val name = file.relativeTo(skillDirectory).invariantSeparatorsPath
                    zip.putNextEntry(ZipEntry(if (file.isDirectory) "$name/" else name).apply { time = 0L })
                    if (file.isFile) file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            install(skillDirectory.name, normalized)
            pendingRoot.deleteRecursively()
        } finally {
            normalized.delete()
        }
    }

    suspend fun discard(preparedId: String) = mutex.withLock {
        val root = File(stagingRoot, UUID.fromString(preparedId).toString())
        ensureDirectChild(root, stagingRoot)
        root.deleteRecursively()
    }

    suspend fun <T> read(
        name: String? = null,
        copyArchive: suspend (String) -> Unit,
        useFiles: suspend (File) -> T,
    ): T {
        val directory = Files.createTempDirectory(stagingRoot.toPath(), "read-").toFile()
        try {
            val archive = File(directory, "skill.zip").apply { createNewFile() }
            val base = File(directory, "files").apply { mkdir() }
            val target = if (name == null) base else File(base, name).also {
                ensureDirectChild(it, base)
                it.mkdir()
            }
            copyArchive(archive.absolutePath)
            val transferLimits = if (name == null) catalogLimits else limits.copy(archiveBytes = limits.extractedBytes)
            archive.inputStream().use { extract(it, target, limit = transferLimits, allowEmpty = name == null) }
            return useFiles(base)
        } finally {
            directory.deleteRecursively()
        }
    }

    /** 先校验并限额解包全部条目，再选取目录，避免通过未选择的条目绕过归档限制。 */
    private fun selectDirectory(pendingRoot: File, directory: String) {
        if (directory.isBlank() || directory.startsWith('/') || '\\' in directory ||
            directory.split('/').any { it.isBlank() || it == "." || it == ".." }
        ) fail(SkillImportFailure.Reason.InvalidSource, "directory must be a relative ZIP directory path.")
        val selected = File(pendingRoot, directory).canonicalFile
        ensureDescendant(selected, pendingRoot.canonicalFile)
        if (!File(selected, "SKILL.md").isFile) {
            fail(SkillImportFailure.Reason.InvalidStructure, "Selected directory must contain SKILL.md.")
        }
        val staging = File(stagingRoot, "selection-${UUID.randomUUID()}")
        try {
            move(selected, staging)
            if (!pendingRoot.deleteRecursively() || !pendingRoot.mkdirs()) {
                fail(SkillImportFailure.Reason.StorageFailure, "Unable to prepare selected skill.")
            }
            move(staging, File(pendingRoot, selected.name))
        } finally { staging.deleteRecursively() }
    }

    private fun extract(input: InputStream, pendingRoot: File, limit: SkillArchiveLimits = limits, allowEmpty: Boolean = false) {
        val limited = LimitedInputStream(input, limit.archiveBytes)
        var entries = 0
        var extractedBytes = 0L
        val canonicalRoot = pendingRoot.canonicalFile
        ZipInputStream(limited.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries += 1
                if (entries > limit.entries) {
                    fail(SkillImportFailure.Reason.TooManyEntries, "The ZIP contains too many entries.")
                }
                val entryName = entry.name
                if (
                    entryName.isBlank() ||
                    entryName.startsWith("/") ||
                    entryName.startsWith("\\") ||
                    '\\' in entryName ||
                    entryName.split('/').any { it == ".." }
                ) {
                    fail(SkillImportFailure.Reason.UnsafeArchive, "The ZIP contains an unsafe path.")
                }
                val target = File(pendingRoot, entryName).canonicalFile
                ensureDescendant(target, canonicalRoot)
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    target.outputStream().buffered().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            extractedBytes += count
                            if (extractedBytes > limit.extractedBytes) {
                                fail(
                                    SkillImportFailure.Reason.ArchiveTooLarge,
                                    "The extracted skill is too large.",
                                )
                            }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                zip.closeEntry()
            }
        }
        if (entries == 0 && !allowEmpty) {
            fail(SkillImportFailure.Reason.InvalidStructure, "The ZIP archive is empty.")
        }
    }

    private fun preparedRoot(id: String): File {
        runCatching { UUID.fromString(id) }.getOrElse {
            fail(
                SkillImportFailure.Reason.PreparedImportNotFound,
                "The prepared skill import no longer exists.",
            )
        }
        val root = File(stagingRoot, id)
        ensureDirectChild(root, stagingRoot)
        if (!root.isDirectory) {
            fail(
                SkillImportFailure.Reason.PreparedImportNotFound,
                "The prepared skill import no longer exists.",
            )
        }
        return root
    }

    private fun move(source: File, destination: File) {
        destination.parentFile?.mkdirs()
        try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            Files.move(source.toPath(), destination.toPath())
        }
    }

    private fun ensureDirectChild(child: File, parent: File) {
        val canonicalParent = parent.canonicalFile
        if (child.canonicalFile.parentFile != canonicalParent) {
            fail(SkillImportFailure.Reason.InvalidSkillName, "The skill path is invalid.")
        }
    }

    private fun ensureDescendant(child: File, parent: File) {
        val prefix = parent.path + File.separator
        if (!child.path.startsWith(prefix)) {
            fail(SkillImportFailure.Reason.UnsafeArchive, "The ZIP contains an unsafe path.")
        }
    }

    private fun fail(
        reason: SkillImportFailure.Reason,
        message: String,
        cause: Throwable? = null,
    ): Nothing = throw SkillImportFailure(reason, message, cause)

    private class LimitedInputStream(
        input: InputStream,
        private val limit: Long,
    ) : FilterInputStream(input) {
        private var count = 0L

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) increment(1)
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val read = super.read(buffer, offset, length)
            if (read > 0) increment(read)
            return read
        }

        private fun increment(amount: Int) {
            count += amount
            if (count > limit) {
                throw SkillImportFailure(
                    SkillImportFailure.Reason.ArchiveTooLarge,
                    "The ZIP archive is too large.",
                )
            }
        }
    }

    private companion object {
        // 目录归档包含每个技能的 SKILL.md 与禁用标记，沿用单技能的总量预算。
        val DEFAULT_CATALOG_LIMITS = SkillArchiveLimits()
    }
}

/** 不可信导入归档的压缩体积、解压体积和条目数限制。 */
internal data class SkillArchiveLimits(
    val archiveBytes: Long = 20L * 1024L * 1024L,
    val extractedBytes: Long = 100L * 1024L * 1024L,
    val entries: Int = 2_000,
)
