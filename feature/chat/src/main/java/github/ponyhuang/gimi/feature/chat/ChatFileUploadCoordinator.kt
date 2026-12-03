package github.ponyhuang.gimi.feature.chat

import github.ponyhuang.gimi.domain.conversation.model.VendorFileUploadCapabilities
import github.ponyhuang.gimi.domain.conversation.model.AttachmentCategory
import github.ponyhuang.gimi.domain.conversation.model.DraftAttachment
import github.ponyhuang.gimi.domain.conversation.repository.UploadedFileEntry
import github.ponyhuang.gimi.domain.conversation.repository.UploadedFileRegistry
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileContentResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileDeleteResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUpload
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileFailureReason
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileGateway
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUploadResult
import github.ponyhuang.gimi.domain.conversation.repository.uploadedFileScope
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.modelcatalog.model.FileIngestMode
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.modelcatalog.model.ResolvedServiceConnection
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 单个文档草稿的厂商上传状态；键为草稿 reference。
 *
 * 上传是 chip 阶段的显式业务操作：失败不静默降级（失败的 chip 提供原地重试），
 * 发送在上传完成前被 UI 禁用，因此消息形态唯一——发送时 file_id 必然就绪。
 */
sealed interface DraftUploadState {
    /** 上传中；发送禁用。 */
    data object Uploading : DraftUploadState

    /** 已就绪；屏上草稿随后被替换为携带 fileId 的副本。 */
    data class Ready(
        val fileId: String,
        val vendor: String,
        val resolvedMimeType: String? = null,
        val requiresDocumentReference: Boolean = false,
    ) : DraftUploadState {
        fun applyTo(draft: DraftAttachment): DraftAttachment = draft.copy(
            fileId = fileId,
            fileVendor = vendor,
            mimeType = resolvedMimeType ?: draft.mimeType,
            category = when {
                requiresDocumentReference -> AttachmentCategory.DOCUMENT
                // 仅识别为图片时才改写类别；视频等原生媒体保持原类别（Kimi 视频上传后仍为 VIDEO）。
                resolvedMimeType != null && resolvedMimeType.startsWith("image/") -> AttachmentCategory.IMAGE
                else -> draft.category
            },
        )
    }

    /** 失败；发送禁用，chip 提供原地重试。 */
    data class Failed(
        val reason: VendorFileFailureReason,
        val message: String? = null,
    ) : DraftUploadState
}

/**
 * 聊天输入框文档草稿的厂商上传编排；助手 / Chatbot / 实时语音三个 surface 共用。
 *
 * 两个入口共用同一套任务去重、状态机与注册表记录（上传成功即记录，与是否发送无关）：
 * - [upload]：chip 阶段预热上传（选完即传）；已带厂商引用的草稿直接忽略。
 * * - [awaitUpload]：发送时补传，挂起至终态。供发送前准备路径兜底：同目标已就绪的草稿
 *   短路复用不重传；连接切换后本地草稿按新目标上传。
 * 上传端点与凭据来自当前选择实例的对话连接解析视图。
 */
class ChatFileUploadCoordinator(
    private val scope: CoroutineScope,
    private val gateway: VendorFileGateway,
    private val registry: UploadedFileRegistry,
    private val resolveConnection: (ModelSelection) -> ResolvedServiceConnection?,
    /** 当前选择是否启用厂商文件上传（实例开关推导的 FILE_REFERENCE 能力）。 */
    private val isFileUploadEnabled: (ModelSelection) -> Boolean,
    /** 当前选择的文档注入形态；EXTRACTED_TEXT 时上传后串行抽取并本地留存。 */
    private val documentIngestMode: (ModelSelection) -> FileIngestMode = { _ ->
        github.ponyhuang.gimi.domain.modelcatalog.model.FileIngestMode.INLINE
    },
) {
    private val _states = MutableStateFlow<Map<String, DraftUploadState>>(emptyMap())
    val states: StateFlow<Map<String, DraftUploadState>> = _states.asStateFlow()

    /** 同一连接换模型仍可复用；端点或凭据变化则是新的上传目标。 */
    private data class UploadTarget(
        val instanceId: String,
        val connectionId: String,
        val vendor: String,
        val protocol: ApiProtocol,
        val endpoint: String,
        val credentialScope: String,
    )

    /** 任务与结果只在同一草稿、同一目标之间共享。 */
    private data class UploadKey(val reference: String, val target: UploadTarget)

    private val jobs = mutableMapOf<UploadKey, Deferred<DraftUploadState>>()
    private val completed = mutableMapOf<UploadKey, DraftUploadState.Ready>()
    private val active = mutableMapOf<String, UploadKey>()

    fun upload(draft: DraftAttachment, selection: ModelSelection) {
        if (draft.isVendorUploaded || !isFileUploadEnabled(selection)) return
        val connection = resolveConnection(selection) ?: return
        if (!draft.requiresVendorUpload(connection.templateId)) return
        uploadFor(draft, connection, documentIngestMode(selection))
    }

    suspend fun awaitUpload(draft: DraftAttachment, selection: ModelSelection): DraftUploadState {
        if (!isFileUploadEnabled(selection)) {
            return DraftUploadState.Failed(VendorFileFailureReason.VENDOR_ERROR, "file upload disabled")
        }
        val connection = resolveConnection(selection)
            ?: return DraftUploadState.Failed(VendorFileFailureReason.VENDOR_ERROR, "connection unresolved")
        if (!draft.requiresVendorUpload(connection.templateId)) {
            return DraftUploadState.Failed(VendorFileFailureReason.VENDOR_ERROR, "unsupported draft category")
        }
        val vendor = connection.templateId.orEmpty()
        // 文件抽屉中的旧式远程引用由调用方处理；本地草稿只能复用同一目标的结果。
        if (draft.fileVendor == vendor &&
            github.ponyhuang.gimi.domain.conversation.model.VendorFileReference.parse(draft.reference) != null
        ) {
            draft.fileId?.let { return DraftUploadState.Ready(it, vendor) }
        }
        return uploadFor(draft, connection, documentIngestMode(selection)).await()
    }

    private fun uploadFor(
        draft: DraftAttachment,
        connection: ResolvedServiceConnection,
        ingestMode: FileIngestMode,
    ): Deferred<DraftUploadState> {
        val target = UploadTarget(
            connection.instanceId,
            connection.connectionId,
            connection.templateId.orEmpty(),
            connection.protocol,
            connection.endpoint.trimEnd('/'),
            credentialScope(connection.apiKey),
        )
        val key = UploadKey(draft.reference, target)
        active[draft.reference] = key
        completed[key]?.let { ready ->
            publish(key, ready)
            return CompletableDeferred(ready)
        }
        publish(key, DraftUploadState.Uploading)
        jobs[key]?.let { return it }
        return scope.async(start = CoroutineStart.LAZY) {
            val task = coroutineContext.job
            try {
                performUpload(draft, connection, key, ingestMode).also { state ->
                    ensureActive()
                    if (jobs[key] === task) {
                        if (state is DraftUploadState.Ready) completed[key] = state
                        publish(key, state)
                    }
                }
            } finally {
                if (jobs[key] === task) jobs.remove(key)
            }
        }.also { task ->
            jobs[key] = task
            task.start()
        }
    }

    private fun publish(key: UploadKey, state: DraftUploadState) {
        // 切换上传目标后，旧请求仍可写注册表，但不能回填当前草稿。
        if (active[key.reference] == key) {
            _states.update { it + (key.reference to state) }
        }
    }

    private suspend fun performUpload(
        draft: DraftAttachment,
        resolved: ResolvedServiceConnection,
        key: UploadKey,
        ingestMode: FileIngestMode,
    ): DraftUploadState {
        val vendor = key.target.vendor
        val result = gateway.upload(
            vendor = vendor,
            protocol = resolved.protocol,
            endpoint = resolved.endpoint.trimEnd('/'),
            apiKey = resolved.apiKey,
            request = VendorFileUpload(
                mimeType = draft.mimeType,
                displayName = draft.displayName,
                filePath = draft.reference,
                categoryHint = draft.category,
            ),
        )
        return when (result) {
            is VendorFileUploadResult.Uploaded -> {
                registry.record(
                    UploadedFileEntry(
                        fileId = result.fileId,
                        vendor = vendor,
                        displayName = draft.displayName,
                        mimeType = result.resolvedMimeType ?: draft.mimeType,
                        bytes = result.bytes,
                        createdAtEpochSeconds = result.createdAtEpochSeconds,
                        connectionScope = resolved.uploadedFileScope(),
                        // 上传时草稿在 cache 目录，不是持久归档副本，不能写作本地绑定：cache
                        // 会被系统回收甚至被新草稿复用，悬空的绑定轻则失效、重则打开错文件。
                        // localPath 只在两处回写真实的工作区路径：发送时 archiveDraftAttachment
                        // 归档收口（AndroidChatAttachmentRepository.read），或打开时下载兜底成功
                        // （resolveVendorPayload）。此处留空与厂商列表刷新写入的 null 一致。
                    ),
                )
                // EXTRACTED_TEXT：抽取是上传链路的一部分——取 Markdown、本地留存、删远端。
                // 任一步失败整个附件按失败处理，不留"看似成功"的 chip。
                if (ingestMode == FileIngestMode.EXTRACTED_TEXT && draft.category == AttachmentCategory.DOCUMENT) {
                    return extractAndStore(vendor, result, resolved)
                }
                DraftUploadState.Ready(
                    result.fileId, vendor, result.resolvedMimeType, result.requiresDocumentReference,
                )
            }
            is VendorFileUploadResult.Failure -> {
                Log.w(TAG, "Vendor file upload failed: reason=${result.reason} vendor=$vendor")
                DraftUploadState.Failed(result.reason, result.message)
            }
        }
    }

    /**
     * 取回厂商抽取文本并本地留存，随后删除远端文件（释放组织存储配额；文本留存后
     * 远端不再是内容真源）。远端删除失败仅记日志——附件已可用，用户可从抽屉重试删除。
     *
     * 成功后切换为独立的本地文档 ID；远端文件 ID 仍用于清理厂商文件。
     */
    private suspend fun extractAndStore(
        vendor: String,
        uploaded: VendorFileUploadResult.Uploaded,
        resolved: ResolvedServiceConnection,
    ): DraftUploadState {
        val endpoint = resolved.endpoint.trimEnd('/')
        val content = gateway.getContent(vendor, resolved.protocol, endpoint, resolved.apiKey, uploaded.fileId)
        val localPath = when (content) {
            is VendorFileContentResult.Success -> content.localPath
            is VendorFileContentResult.Failure -> {
                Log.w(TAG, "Extracted text fetch failed: reason=${content.reason} vendor=$vendor")
                return DraftUploadState.Failed(content.reason, content.message)
            }
        }
        val file = File(localPath)
        val text = try {
            withContext(Dispatchers.IO) {
                if (file.length() <= MAX_EXTRACTED_TEXT_BYTES) file.readText() else null
            }
        } catch (e: IOException) {
            Log.w(TAG, "Extracted text read failed", e)
            return DraftUploadState.Failed(VendorFileFailureReason.NETWORK, e.message)
        } finally {
            file.delete()
        }
        if (text == null) {
            return DraftUploadState.Failed(
                VendorFileFailureReason.TOO_LARGE,
                "抽取文本超过 ${MAX_EXTRACTED_TEXT_BYTES / (1024 * 1024)} MB 上限，请拆分或精简文件",
            )
        }
        val localId = "local-${UUID.randomUUID()}"
        registry.bindExtractedText(vendor, localId, text)
        // 正文已独立留存，成功清理远端只影响该连接的列表记录。
        val deleted = gateway.deleteFile(vendor, resolved.protocol, endpoint, resolved.apiKey, uploaded.fileId)
        if (deleted is VendorFileDeleteResult.Failure) {
            Log.w(TAG, "Remote delete after extraction failed: vendor=$vendor reason=${deleted.reason}")
        }
        return DraftUploadState.Ready(localId, vendor, uploaded.resolvedMimeType, uploaded.requiresDocumentReference)
    }

    private companion object {
        const val TAG = "ChatFileUpload"

        /** 单文件抽取文本上限：超过即按 TOO_LARGE 拒绝，不做无限注入。 */
        const val MAX_EXTRACTED_TEXT_BYTES = 2L * 1024 * 1024

        // 此键仅用于进程内上传任务去重，凭据不会成为状态键的一部分。
        val taskScopeKey = javax.crypto.KeyGenerator.getInstance("HmacSHA256").generateKey()

        fun credentialScope(apiKey: String): String = java.util.Base64.getEncoder().encodeToString(
            javax.crypto.Mac.getInstance("HmacSHA256").apply { init(taskScopeKey) }
                .doFinal(apiKey.toByteArray(Charsets.UTF_8)),
        )
    }

    /** 清理引用对应的上传状态（附件移除或发送完成后）。 */
    fun clear(references: Collection<String>) {
        references.forEach(active::remove)
        completed.keys.removeAll { it.reference in references }
        jobs.keys.filter { it.reference in references }.forEach { jobs.remove(it)?.cancel() }
        _states.update { current -> current - references.toSet() }
    }

    /** 清空全部状态（会话切换/草稿清空）。 */
    fun clearAll() {
        clear(active.keys.toList())
    }
}

internal fun DraftAttachment.requiresVendorUpload(vendor: String?): Boolean =
    VendorFileUploadCapabilities.forVendor(vendor).uploads(category)
