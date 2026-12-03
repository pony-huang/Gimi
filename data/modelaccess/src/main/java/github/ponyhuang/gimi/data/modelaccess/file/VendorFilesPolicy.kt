package github.ponyhuang.gimi.data.modelaccess.file

import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUpload
import java.io.File

/** 文件上传经过厂商校验后的 multipart 字段，以及发送侧需要的引用信息。 */
internal data class PreparedVendorFileUpload(
    val mimeType: String,
    val purpose: String?,
    val resolvedMimeType: String? = null,
    val requiresDocumentReference: Boolean = false,
)

/** 文件 API 的厂商差异，处理上传格式和用途。 */
internal interface VendorFilesPolicy {
    /** 无法接受的文件或用途返回 null。 */
    suspend fun prepare(file: File, request: VendorFileUpload): PreparedVendorFileUpload?
}
