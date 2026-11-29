package github.ponyhuang.gimi.data.modelaccess.file

import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUpload
import java.io.File
import okhttp3.MediaType.Companion.toMediaTypeOrNull

/** 文件上传经过厂商校验后的 multipart 字段，以及发送侧需要的引用信息。 */
internal data class PreparedVendorFileUpload(
    val mimeType: String,
    val purpose: String?,
    val resolvedMimeType: String? = null,
    val requiresDocumentReference: Boolean = false,
)

/** 文件 API 的厂商差异，包括上传约束和兼容协议约定。 */
internal interface VendorFilesPolicy {
    val supportsContentDownload: Boolean get() = true
    val anthropicBetaHeader: String? get() = null
    val anthropicCursorParameter: String get() = "page"

    fun nextAnthropicCursor(page: String?, hasMore: Boolean, lastId: String?): String? = page

    /** 无法接受的文件或用途返回 null。 */
    suspend fun prepare(file: File, request: VendorFileUpload, protocol: FileProtocol): PreparedVendorFileUpload?
}

internal object VendorFilesPolicyFactory {
    private val policies = listOf(
        ("deepseek" to FileProtocol.ANTHROPIC) to DeepSeekFilesPolicy,
        ("deepseek" to FileProtocol.OPENAI_COMPATIBLE) to DeepSeekFilesPolicy,
    ).let { registrations ->
        registrations.toMap().also {
            require(it.size == registrations.size) { "Duplicate vendor Files policy" }
        }
    }

    private val defaultPolicy = object : VendorFilesPolicy {
        override suspend fun prepare(
            file: File,
            request: VendorFileUpload,
            protocol: FileProtocol,
        ): PreparedVendorFileUpload = PreparedVendorFileUpload(
            mimeType = request.mimeType.trim().toMediaTypeOrNull()?.toString() ?: "application/octet-stream",
            purpose = if (protocol == FileProtocol.ANTHROPIC) {
                null
            } else {
                "user_data"
            },
        )
    }

    fun forConnection(vendor: String, protocol: FileProtocol): VendorFilesPolicy =
        policies[vendor to protocol] ?: defaultPolicy
}
