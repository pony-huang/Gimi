package github.ponyhuang.gimi.data.conversation.testing

import github.ponyhuang.gimi.domain.conversation.repository.UploadedFileEntry
import github.ponyhuang.gimi.domain.conversation.repository.UploadedFileRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * 进程内 [UploadedFileRegistry] 假实现：记录与归档绑定全部存内存映射，键为
 * `<vendor>/<fileId>`，供 JVM 单测隔离 Room 与真文件系统。
 */
class FakeUploadedFileRegistry : UploadedFileRegistry {
    private val entries = MutableStateFlow<Map<String, UploadedFileEntry>>(emptyMap())
    private val extractedTexts = mutableMapOf<String, String>()

    /** 当前全部记录；测试断言辅助。 */
    val all: Collection<UploadedFileEntry> get() = entries.value.values

    override suspend fun record(entry: UploadedFileEntry) {
        entries.value = entries.value + (key(entry.vendor, entry.fileId, entry.connectionScope) to entry)
    }

    override fun entriesFor(vendor: String, connectionScope: String): Flow<List<UploadedFileEntry>> =
        entries.map { current ->
            current.values
                .filter { it.vendor == vendor && it.connectionScope == connectionScope }
                .sortedByDescending { it.createdAtEpochSeconds }
        }

    override suspend fun localPathFor(vendor: String, fileId: String): String? =
        entries.value[key(vendor, fileId)]?.localPath

    override suspend fun bindLocalFile(vendor: String, fileId: String, localPath: String) {
        val current = entries.value[key(vendor, fileId)] ?: return
        entries.value = entries.value + (key(vendor, fileId) to current.copy(localPath = localPath))
    }

    override suspend fun remove(vendor: String, fileId: String, connectionScope: String) {
        entries.value = entries.value - key(vendor, fileId, connectionScope)
    }

    override suspend fun reconcile(additions: List<UploadedFileEntry>, stale: List<UploadedFileEntry>) {
        stale.forEach { remove(it.vendor, it.fileId, it.connectionScope) }
        additions.forEach { record(it) }
    }

    override suspend fun extractedTextFor(vendor: String, fileId: String): String? =
        extractedTexts[key(vendor, fileId)]

    override suspend fun bindExtractedText(vendor: String, fileId: String, text: String) {
        extractedTexts[key(vendor, fileId)] = text
    }

    private fun key(vendor: String, fileId: String, scope: String = "") = "$vendor/$scope/$fileId"
}
