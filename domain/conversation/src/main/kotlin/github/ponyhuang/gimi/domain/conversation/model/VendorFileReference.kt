package github.ponyhuang.gimi.domain.conversation.model

/**
 * 厂商文件引用的私有 URI 约定：`gimi-file://<vendor>/<fileId>`。
 *
 * 会话与 ADK `FileData` 始终携带该引用（而不是本地路径），历史重放由对应厂商适配器
 * 直通转换为协议的 file 块——重放不读本地文件、不上传、不做内容哈希，fileId 是唯一真源。
 * 其他厂商适配器收到该 scheme 按"不支持的媒体"降级，天然隔离。
 *
 * [vendor] 使用厂商模板 ID（如 `deepseek`）；fileId 由厂商 Files API 签发，本地不缓存。
 */
object VendorFileReference {
    const val SCHEME: String = "gimi-file"

    /** 组装会话内传递的私有引用 URI。 */
    fun uri(vendor: String, fileId: String): String = "$SCHEME://$vendor/$fileId"

    private const val DOCUMENT_SUFFIX = "#document"
    private const val VIDEO_SUFFIX = "#video"

    /** 保留通过识别用途上传的图片的文档引用方式，供历史重放。 */
    fun forAttachment(vendor: String, fileId: String, attachment: FileAttachment): String {
        val base = uri(vendor, fileId)
        return when {
            VendorFileUploadCapabilities.forVendor(vendor).uploadsImages && attachment.category == AttachmentCategory.DOCUMENT &&
                attachment.mimeType.startsWith("image/")
            -> base + DOCUMENT_SUFFIX
            // 视频以原生媒体语义引用：聊天侧据此产出 video_url 块而非 file 块。
            attachment.category == AttachmentCategory.VIDEO -> base + VIDEO_SUFFIX
            else -> base
        }
    }

    fun usesDocumentReference(uri: String): Boolean =
        uri.startsWith("$SCHEME://") && uri.endsWith(DOCUMENT_SUFFIX) &&
            VendorFileUploadCapabilities.forVendor(uri.removePrefix("$SCHEME://").substringBefore('/')).uploadsImages

    /** 视频引用：发送侧据此把 file 块改写为厂商原生 video_url 块。 */
    fun usesVideoReference(uri: String): Boolean =
        uri.startsWith("$SCHEME://") && uri.endsWith(VIDEO_SUFFIX)

    /** 解析私有引用；非该 scheme 或缺段时返回 null。 */
    fun parse(uri: String): Pair<String, String>? {
        val prefix = "$SCHEME://"
        if (!uri.startsWith(prefix)) return null
        val rest = uri.removePrefix(prefix)
        val vendor = rest.substringBefore('/')
        val fileId = rest.substringAfter('/', missingDelimiterValue = "").let {
            when {
                usesDocumentReference(uri) -> it.removeSuffix(DOCUMENT_SUFFIX)
                usesVideoReference(uri) -> it.removeSuffix(VIDEO_SUFFIX)
                else -> it
            }
        }
        if (vendor.isEmpty() || fileId.isEmpty()) return null
        return vendor to fileId
    }
}
