package github.ponyhuang.gimi.data.conversation.repository

import github.ponyhuang.gimi.data.conversation.local.ExtractedDocumentEntity
import github.ponyhuang.gimi.data.conversation.local.UploadedFileDao
import github.ponyhuang.gimi.data.conversation.local.UploadedFileEntity
import github.ponyhuang.gimi.domain.conversation.repository.UploadedFileEntry
import github.ponyhuang.gimi.domain.conversation.repository.UploadedFileRegistry
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 已上传文件列表与会话文档正文的 Room 实现。 */
@Singleton
class DefaultUploadedFileRegistry @Inject constructor(
    private val dao: UploadedFileDao,
) : UploadedFileRegistry {

    override suspend fun record(entry: UploadedFileEntry) {
        dao.upsert(entry.toEntity())
    }

    override fun entriesFor(vendor: String, connectionScope: String): Flow<List<UploadedFileEntry>> =
        dao.observeForScope(vendor, connectionScope).map { entities ->
            entities.map { entity ->
                UploadedFileEntry(
                    fileId = entity.fileId,
                    vendor = entity.vendor,
                    displayName = entity.displayName,
                    mimeType = entity.mimeType,
                    bytes = entity.bytes,
                    createdAtEpochSeconds = entity.createdAtEpochSeconds,
                    localPath = entity.localPath,
                    connectionScope = entity.connectionScope,
                )
            }
        }

    override suspend fun localPathFor(vendor: String, fileId: String): String? =
        dao.extractedDocument(fileId, vendor)?.localPath ?: dao.localPath(fileId, vendor)

    override suspend fun bindLocalFile(vendor: String, fileId: String, localPath: String) {
        if (dao.bindExtractedDocumentPath(fileId, vendor, localPath) == 0) {
            dao.bindLocalPath(fileId, vendor, localPath)
        }
    }

    override suspend fun remove(vendor: String, fileId: String, connectionScope: String) {
        dao.delete(fileId, vendor, connectionScope)
    }

    override suspend fun reconcile(additions: List<UploadedFileEntry>, stale: List<UploadedFileEntry>) {
        dao.reconcile(additions.map { it.toEntity() }, stale.map { it.toEntity() })
    }

    override suspend fun extractedTextFor(vendor: String, fileId: String): String? =
        dao.extractedDocument(fileId, vendor)?.text

    override suspend fun bindExtractedText(vendor: String, fileId: String, text: String) {
        dao.storeExtractedDocument(ExtractedDocumentEntity(vendor, fileId, text))
    }

    private fun UploadedFileEntry.toEntity() = UploadedFileEntity(
        fileId = fileId,
        vendor = vendor,
        displayName = displayName,
        mimeType = mimeType,
        bytes = bytes,
        createdAtEpochSeconds = createdAtEpochSeconds,
        localPath = localPath,
        connectionScope = connectionScope,
    )
}
