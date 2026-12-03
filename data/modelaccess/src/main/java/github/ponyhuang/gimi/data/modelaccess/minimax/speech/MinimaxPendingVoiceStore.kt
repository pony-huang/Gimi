package github.ponyhuang.gimi.data.modelaccess.minimax.speech

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 本地记录的 MiniMax 待激活克隆音色条目。
 *
 * MiniMax 快速复刻生成的 `voice_id` 在首次正式语音合成前处于未激活状态（7 天有效），
 * 远端 `/v1/get_voice` 暂不返回。本条目用于在该窗口期向音色选择器和列表工具暴露可用 ID。
 *
 * @property voiceId 自定义或生成的音色唯一标识符。
 * @property createdAtEpochSeconds 复刻成功时的 Unix 时间戳（秒）。
 */
@Serializable
data class MinimaxPendingVoice(
    val voiceId: String,
    val createdAtEpochSeconds: Long,
)

/**
 * 落盘的待激活音色单条记录，带凭据与主机的不可逆作用域摘要。
 *
 * @property scopeKey 主机与凭据计算的 SHA-256 十六进制摘要（不含明文凭据）。
 * @property voiceId 音色唯一标识符。
 * @property createdAtEpochSeconds 创建时的 Unix 时间戳（秒）。
 */
@Serializable
private data class PendingVoiceRecord(
    val scopeKey: String,
    val voiceId: String,
    val createdAtEpochSeconds: Long,
)

/**
 * 待激活音色落盘 JSON 的根快照容器。
 *
 * @property entries 当前尚未过期的全部待激活音色记录。
 */
@Serializable
private data class PendingVoiceSnapshot(
    val entries: List<PendingVoiceRecord> = emptyList(),
)

/**
 * MiniMax 7 天待激活克隆音色的本地持久化存储。
 *
 * 按主机与凭据的不可逆摘要分域隔离，磁盘不落盘原始 API Key；
 * 读写使用原子临时文件替换并受协程互斥锁保护。
 */
class MinimaxPendingVoiceStore(
    private val directory: File,
    private val clockEpochSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val storeFile: File get() = File(directory, FILE_NAME)

    suspend fun record(
        baseUrl: String,
        apiKey: String,
        voiceId: String,
        createdAtEpochSeconds: Long = clockEpochSeconds(),
    ) {
        val trimmedVoiceId = voiceId.trim()
        if (trimmedVoiceId.isEmpty()) return
        val scope = scopeKey(baseUrl, apiKey) ?: return
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val now = clockEpochSeconds()
                val active = readRecordsLocked().filter { !isExpired(it, now) }
                val updated = active.filterNot {
                    it.scopeKey == scope && it.voiceId == trimmedVoiceId
                } + PendingVoiceRecord(
                    scopeKey = scope,
                    voiceId = trimmedVoiceId,
                    createdAtEpochSeconds = createdAtEpochSeconds,
                )
                writeRecordsLocked(updated)
            }
        }
    }

    suspend fun listPending(baseUrl: String, apiKey: String): List<MinimaxPendingVoice> {
        val scope = scopeKey(baseUrl, apiKey) ?: return emptyList()
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val now = clockEpochSeconds()
                val raw = readRecordsLocked()
                val unexpired = raw.filter { !isExpired(it, now) }
                if (unexpired.size != raw.size) {
                    writeRecordsLocked(unexpired)
                }
                unexpired
                    .filter { it.scopeKey == scope }
                    .sortedByDescending { it.createdAtEpochSeconds }
                    .map { MinimaxPendingVoice(it.voiceId, it.createdAtEpochSeconds) }
            }
        }
    }

    suspend fun reconcileWithRemote(
        baseUrl: String,
        apiKey: String,
        activatedVoiceIds: Set<String>,
    ): List<MinimaxPendingVoice> {
        val scope = scopeKey(baseUrl, apiKey) ?: return emptyList()
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val now = clockEpochSeconds()
                val raw = readRecordsLocked()
                val remaining = raw.filter { record ->
                    !isExpired(record, now) &&
                        !(record.scopeKey == scope && record.voiceId in activatedVoiceIds)
                }
                if (remaining.size != raw.size) {
                    writeRecordsLocked(remaining)
                }
                remaining
                    .filter { it.scopeKey == scope }
                    .sortedByDescending { it.createdAtEpochSeconds }
                    .map { MinimaxPendingVoice(it.voiceId, it.createdAtEpochSeconds) }
            }
        }
    }

    private fun isExpired(record: PendingVoiceRecord, nowEpochSeconds: Long): Boolean =
        nowEpochSeconds - record.createdAtEpochSeconds >= PENDING_TTL_SECONDS

    private fun readRecordsLocked(): List<PendingVoiceRecord> {
        val file = storeFile
        if (!file.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<PendingVoiceSnapshot>(file.readText(Charsets.UTF_8)).entries
        }.getOrElse { emptyList() }
    }

    private fun writeRecordsLocked(records: List<PendingVoiceRecord>) {
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IllegalStateException("Unable to create pending voice directory: ${directory.path}")
        }
        val target = storeFile
        val tmp = File(directory, "$FILE_NAME.tmp")
        tmp.writeText(
            json.encodeToString(PendingVoiceSnapshot(records)),
            Charsets.UTF_8,
        )
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun scopeKey(baseUrl: String, apiKey: String): String? {
        val effectiveKey = apiKey.substringBefore(',').trim()
        if (effectiveKey.isEmpty()) return null
        val parsed = baseUrl.trim().toHttpUrlOrNull()
        val hostPart = if (parsed != null) {
            val host = parsed.host.lowercase()
            val defaultPort = if (parsed.scheme == "https") 443 else 80
            if (parsed.port != defaultPort) "$host:${parsed.port}" else host
        } else {
            DEFAULT_SCOPE_HOST
        }
        val material = "$hostPart\n$effectiveKey"
        val digest = MessageDigest.getInstance("SHA-256").digest(material.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val PENDING_TTL_SECONDS: Long = 7L * 24L * 60L * 60L
        private const val FILE_NAME = "pending_voices.json"
        private const val DEFAULT_SCOPE_HOST = "api.minimaxi.com"
    }
}
