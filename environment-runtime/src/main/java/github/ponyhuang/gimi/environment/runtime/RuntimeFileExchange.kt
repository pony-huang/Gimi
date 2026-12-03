package github.ponyhuang.gimi.environment.runtime

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

/** 文件先完整写入暂存区，验证后原子发布；半成品不会成为可执行资源。 */
internal class RuntimeFileExchange(private val workspace: File) {
    fun importFile(path: String, input: InputStream): String {
        val target = RuntimeEngine.contained(workspace, path)
        require(target != workspace.canonicalFile)
        target.parentFile!!.mkdirs()
        val staging = File(target.parentFile, ".transfer-${UUID.randomUUID()}")
        try {
            staging.outputStream().use { copyBounded(input, it) }
            Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { staging.delete() }
        return target.relativeTo(workspace).invariantSeparatorsPath
    }

    fun prepareSkill(writeArchive: (OutputStream) -> Unit): String {
        val cache = File(workspace, ".skills").apply { mkdirs() }
        val archive = File.createTempFile("skill-", ".zip", cache)
        val staging = File(cache, ".prepare-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            archive.outputStream().use(writeArchive)
            require(archive.length() <= LIMIT)
            val digest = MessageDigest.getInstance("SHA-256")
            archive.inputStream().use { source ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            val target = File(cache, hash)
            if (!target.isDirectory) {
                archive.inputStream().use { extractSkill(it, staging) }
                synchronized(RuntimeFileExchange::class.java) {
                    if (!target.exists()) Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                }
            }
            return ".skills/$hash"
        } finally { archive.delete(); staging.deleteRecursively() }
    }

    companion object {
        internal const val LIMIT = 100L * 1024 * 1024
        internal const val SKILL_ENTRY_LIMIT = 2_000

        /** 安装与会话快照使用同一套 ZIP 路径和体积校验，调用方持有独立暂存目录。 */
        internal fun extractSkill(input: InputStream, staging: File) {
            ZipInputStream(input.buffered()).use { zip ->
                val paths = mutableSetOf<String>()
                var total = 0L
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val path = entry.name.trimEnd('/')
                    require('\\' !in path && path.split('/').none { it.isEmpty() || it == "." || it == ".." })
                    require(paths.add(path) && paths.size <= SKILL_ENTRY_LIMIT)
                    val target = RuntimeEngine.contained(staging, path)
                    if (entry.isDirectory) {
                        Files.createDirectories(target.toPath())
                    } else {
                        Files.createDirectories(target.parentFile!!.toPath())
                        target.outputStream().use { total += copyBounded(zip, it, LIMIT - total) }
                    }
                }
            }
            require(File(staging, "SKILL.md").isFile)
        }

        internal fun copyBounded(input: InputStream, output: OutputStream, limit: Long = LIMIT): Long {
            var total = 0L
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) return total
                total += count
                require(total <= limit) { "File exceeds transfer limit" }
                output.write(buffer, 0, count)
            }
        }
    }
}
