package github.ponyhuang.gimi.domain.conversation.model

import kotlinx.serialization.Serializable
import java.io.File
import java.util.UUID
import java.security.MessageDigest
import kotlin.time.Clock


/**
 * 消息角色：用于驱动气泡的显示样式和对齐方向。
 */
enum class MessageRole {
    /** 用户消息 —— 靠右，主题色背景 */
    User,

    /** AI 助手消息 —— 靠左，浅色背景 */
    Assistant
}

/**
 * 渲染相关的消息模型 — 对应 adk-web 的 UiEvent 字段最小集。
 *
 * @param id 唯一标识（与上游 `Event.id` 对齐；合并 partial 时保持不变）
 * @param invocationId 上游 invocation id，用于关联同一 turn 的多个 Event
 * @param author 上游 Event.author（"user" 或 agent 名）
 * @param role 派生出的气泡角色
 * @param textParts 文本分段（支持 thought / 普通文本分段，与 adk-web `textParts` 对齐）
 * @param functionCalls 工具调用列表
 * @param functionResponses 工具响应列表
 * @param error 错误信息（来自 Event.errorMessage / errorCode）
 * @param partial 当前 Event 块是否仍是 partial（流式累积未结束）
 * @param turnComplete 当前 turn 是否已结束
 * @param timestamp 毫秒时间戳
 */
@Serializable
data class Message(
    val id: String = UUID.randomUUID().toString(),
    val invocationId: String? = null,
    val author: String,
    val role: MessageRole,
    /** 用户已提交的结构化 UI 事件；不把协议 JSON 当作普通正文展示。 */
    val a2uiInteraction: github.ponyhuang.gimi.domain.a2ui.A2uiInteraction? = null,
    val textParts: List<TextPart> = emptyList(),
    val fileAttachments: List<FileAttachment> = emptyList(),
    val functionCalls: List<FunctionCallView> = emptyList(),
    val functionResponses: List<FunctionResponseView> = emptyList(),
    val error: String? = null,
    val partial: Boolean = false,
    val turnComplete: Boolean = false,
    val timestamp: Long = Clock.System.now().toEpochMilliseconds(),
    /** 子任务进度作为时间线活动，不作为另一条助手正文。 */
    val subtaskBatch: SubtaskBatch? = null,
    /** 原生实时通话的用户转写，无法通过文本重试恢复原回合。 */
    val isNativeRealtimeTranscript: Boolean = false,
    val webCitations: List<WebCitation> = emptyList(),
)

/** 原生实时用户转写在持久化事件中的来源标记。 */
const val NATIVE_REALTIME_TRANSCRIPT_METADATA_KEY = "native_realtime_transcript"

/**
 * A validated image, audio, or document attached to a chat message.
 *
 * [payloadReference] — the absolute path of the app-owned copy — is the primary source of
 * truth: it is what the runner hands to ADK as `FileData.fileUri` and what the UI renders
 * from. [inlineData] is only populated for attachments that have no backing file, i.e. those
 * restored from an ADK `inlineData` part; keeping bytes off the model lets a long
 * conversation hold thumbnails rather than every original payload.
 *
 * @property isMissing 仅在历史还原阶段为 true：[payloadReference] 指向的文件已不存在（例如
 *   被用户从工作区删除）。此类附件必须降级渲染为缺失占位，禁止预览/播放，重发时应被剔除。
 */
@Serializable
data class FileAttachment(
    val mimeType: String,
    val id: String,
    val sizeBytes: Long,
    val displayName: String = "",
    val payloadReference: String? = null,
    val inlineData: ByteArray? = null,
    val isMissing: Boolean = false,
    /** 厂商 Files API 签发的 file_id；仅"上传引用"类附件非空（见 [VendorFileReference]）。 */
    val fileId: String? = null,
    /** [fileId] 归属的厂商模板 ID（如 `deepseek`）；与 [fileId] 同时设置。 */
    val fileVendor: String? = null,
    val category: AttachmentCategory = categoryFor(mimeType, displayName, fileVendor),
) {
    init {
        require(payloadReference != null || inlineData != null || fileId != null) {
            "Attachment $displayName has neither a payload reference, inline data nor a vendor file id"
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as FileAttachment

        if (mimeType != other.mimeType) return false
        if (id != other.id) return false
        if (displayName != other.displayName) return false
        if (sizeBytes != other.sizeBytes) return false
        if (payloadReference != other.payloadReference) return false
        if (isMissing != other.isMissing) return false
        if (fileId != other.fileId) return false
        if (fileVendor != other.fileVendor) return false
        if (category != other.category) return false
        // Usually null, so the full-payload comparison is skipped outright.
        if (!inlineData.contentEquals(other.inlineData)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = mimeType.hashCode()
        result = 31 * result + id.hashCode()
        result = 31 * result + displayName.hashCode()
        result = 31 * result + sizeBytes.hashCode()
        result = 31 * result + (payloadReference?.hashCode() ?: 0)
        result = 31 * result + isMissing.hashCode()
        result = 31 * result + (fileId?.hashCode() ?: 0)
        result = 31 * result + (fileVendor?.hashCode() ?: 0)
        result = 31 * result + category.hashCode()
        result = 31 * result + (inlineData?.contentHashCode() ?: 0)
        return result
    }

    companion object {
        /**
         * Describes an attachment already persisted at [file] **without reading its bytes**.
         *
         * The persisted file is named after the attachment id (plus an extension, when the
         * type is known), so the id stays stable across a session restore.
         */
        fun fromFile(
            file: File,
            mimeType: String,
            displayName: String = "",
            category: AttachmentCategory? = null,
        ): FileAttachment = FileAttachment(
            mimeType = mimeType,
            id = file.nameWithoutExtension,
            sizeBytes = file.length(),
            displayName = displayName,
            payloadReference = file.absolutePath,
            category = category ?: categoryFor(mimeType, displayName),
        )

        /** Wraps bytes that have no backing file, deriving a content-addressed id. */
        fun fromBytes(
            mimeType: String,
            data: ByteArray,
            displayName: String = "",
        ): FileAttachment = FileAttachment(
            mimeType = mimeType,
            id = stableAttachmentId(mimeType, displayName, data),
            sizeBytes = data.size.toLong(),
            displayName = displayName,
            inlineData = data,
        )

        /**
         * 描述一个已上传到厂商文件服务的附件：构造时本地无副本，会话内以
         * [VendorFileReference] 私有引用传递，历史重放直通 file_id。本地归档副本可经
         * 注册表绑定还原或厂商下载兜底重建（见 [VendorAttachmentResolver]），届时
         * [payloadReference] 与 [fileId] 并存。
         *
         * @param bytes 厂商响应的文件大小；未知时为 0。
         */
        fun fromVendorReference(
            vendor: String,
            fileId: String,
            mimeType: String,
            displayName: String,
            bytes: Long = 0L,
            category: AttachmentCategory? = null,
        ): FileAttachment = FileAttachment(
            mimeType = mimeType,
            id = "vendor-$fileId",
            sizeBytes = bytes,
            displayName = displayName,
            fileId = fileId,
            fileVendor = vendor,
            category = category ?: categoryFor(mimeType, displayName, vendor),
        )

        /**
         * SHA-256 over the payload and its identifying metadata.
         *
         * Doubles as the on-disk file name, which makes identical payloads deduplicate against
         * the same file — so this algorithm must stay byte-for-byte stable.
         */
        fun stableAttachmentId(
            mimeType: String,
            displayName: String,
            data: ByteArray,
        ): String {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(mimeType.toByteArray())
            digest.update(0)
            digest.update(displayName.toByteArray())
            digest.update(0)
            return digest.digest(data).joinToString("") { byte -> "%02x".format(byte) }
        }
    }
}

/**
 * 文本分段 — 与 adk-web 的 `{ text, thought }` 对齐。
 *
 * @param id 稳定 id；用于把 reducer 产生的文本 delta 路由到对应的渲染订阅者
 *           （`StreamingMarkdownState`）。同一段文本在 partial 合并中保持 id 不变。
 *           同一消息内必须唯一：id 是 delta channel 的键，两段撞 id 会让两段文本的增量
 *           汇入同一个订阅者（例如思考段被正文段吃掉）。
 * @param text 文本内容
 * @param thought 是否是思考段；与上一段 `thought` 不同时将开启新的分段
 */
@Serializable
data class TextPart(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val thought: Boolean = false,
)

/**
 * 工具调用视图（`FunctionCall` 的 UI 适配类型，避免把 ADK 的内部类型直接透到 UI 层）。
 *
 * @param id 工具调用 id（与 FunctionResponse 配对）
 * @param name 工具名
 * @param argsSummary 参数摘要字符串（用于 chip 显示）
 * @param confirmationOriginalCallId 确认协议信令所指向的原始工具调用 id
 * @param confirmationOriginalToolName 确认协议信令所指向的原始工具名
 */
@Serializable
data class FunctionCallView(
    val id: String,
    val name: String,
    val argsSummary: String,
    val confirmationOriginalCallId: String? = null,
    val confirmationOriginalToolName: String? = null,
)

/**
 * 工具响应视图。
 *
 * @param id 工具调用 id（与 FunctionCall 配对）
 * @param name 工具名
 * @param localFileSearchResult 本地文件搜索工具返回的结构化结果
 * @param confirmationApproved 确认协议中的用户决定；非确认响应为 null
 */
@Serializable
data class FunctionResponseView(
    val id: String,
    val name: String,
    val localFileSearchResult: LocalFileSearchResult? = null,
    val confirmationApproved: Boolean? = null,
    /** Validated native UI revision returned by the UI generation tool. */
    val a2uiDocument: github.ponyhuang.gimi.domain.a2ui.A2uiDocument? = null,
    /** The generation tool exhausted its format correction; diagnostic details remain in the tool result. */
    val a2uiFailed: Boolean = false,
    /** 异步创建的输入和状态；完成后仍保留，供关联原消息。 */
    val a2uiTask: github.ponyhuang.gimi.domain.a2ui.A2uiGenerationTask? = null,
)

/**
 * 消息工厂方法。集中管理 `Message` 的常见构造方式，避免在 ViewModel 里重复字段。
 */
object Messages {

    /**
     * 用户消息 — 直接来自输入文本，无 thought、无工具调用、无错误。
     */
    fun fromUser(
        text: String,
        fileAttachments: List<FileAttachment> = emptyList(),
        id: String = UUID.randomUUID().toString(),
        timestamp: Long = Clock.System.now().toEpochMilliseconds(),
    ): Message = Message(
        id = id,
        author = "user",
        role = MessageRole.User,
        textParts = text.takeIf(String::isNotBlank)?.let {
            listOf(TextPart(text = it, thought = false))
        }.orEmpty(),
        fileAttachments = fileAttachments,
        timestamp = timestamp,
    )

    /**
     * 助手消息 — 由 reducer 构造，初始无文本，由后续 Event 填充。
     */
    fun fromAssistant(
        id: String = UUID.randomUUID().toString(),
        invocationId: String? = null,
        author: String = "assistant",
        timestamp: Long = Clock.System.now().toEpochMilliseconds(),
    ): Message = Message(
        id = id,
        invocationId = invocationId,
        author = author,
        role = MessageRole.Assistant,
        timestamp = timestamp,
    )

    /**
     * 错误消息 — 由 reducer 在收到带 errorCode / errorMessage 的 Event 时构造。
     */
    fun fromError(
        error: String,
        invocationId: String? = null,
        timestamp: Long = Clock.System.now().toEpochMilliseconds(),
    ): Message = Message(
        invocationId = invocationId,
        author = "assistant",
        role = MessageRole.Assistant,
        error = error,
        textParts = emptyList(),
        timestamp = timestamp,
    )
}

private fun categoryFor(mimeType: String, displayName: String, vendor: String? = null): AttachmentCategory {
    val resolvedByVendor = VendorFileUploadCapabilities.forVendor(vendor).resolvesMimeFromContent
    return requireNotNull(
        AttachmentCategory.from(mimeType, if (resolvedByVendor) "" else displayName)
            ?: AttachmentCategory.DOCUMENT.takeIf { resolvedByVendor },
    ) { "Unsupported attachment type: $mimeType ($displayName)" }
}
