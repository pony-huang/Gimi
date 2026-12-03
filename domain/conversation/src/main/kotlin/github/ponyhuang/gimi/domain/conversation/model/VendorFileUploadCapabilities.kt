package github.ponyhuang.gimi.domain.conversation.model

/** 文件网关向附件入口提供的能力，不包含协议字段或厂商用途值。 */
data class VendorFileUploadCapabilities(
    val resolvesMimeFromContent: Boolean = false,
    val uploadsImages: Boolean = false,
    val uploadsVideos: Boolean = false,
) {
    fun uploads(category: AttachmentCategory): Boolean = when (category) {
        AttachmentCategory.DOCUMENT -> true
        AttachmentCategory.IMAGE -> uploadsImages
        AttachmentCategory.VIDEO -> uploadsVideos
        else -> false
    }

    companion object {
        private val defaults = VendorFileUploadCapabilities()
        private val byVendor = mapOf(
            "deepseek" to VendorFileUploadCapabilities(resolvesMimeFromContent = true, uploadsImages = true),
            // Kimi：视频走 purpose=video 上传（大视频无法内联），图片保持 base64 内联不上传；
            // 服务端按内容识别 MIME，本地歧义 MIME 由策略层做签名探测兜底。
            "kimi" to VendorFileUploadCapabilities(resolvesMimeFromContent = true, uploadsVideos = true),
        )

        fun forVendor(vendor: String?): VendorFileUploadCapabilities = byVendor[vendor] ?: defaults
    }
}
