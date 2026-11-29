package github.ponyhuang.gimi.domain.conversation.model

/** 文件网关向附件入口提供的能力，不包含协议字段或厂商用途值。 */
data class VendorFileUploadCapabilities(
    val resolvesMimeFromContent: Boolean = false,
    val uploadsImages: Boolean = false,
) {
    fun uploads(category: AttachmentCategory): Boolean =
        category == AttachmentCategory.DOCUMENT || (uploadsImages && category == AttachmentCategory.IMAGE)

    companion object {
        private val defaults = VendorFileUploadCapabilities()
        private val byVendor = mapOf(
            "deepseek" to VendorFileUploadCapabilities(resolvesMimeFromContent = true, uploadsImages = true),
        )

        fun forVendor(vendor: String?): VendorFileUploadCapabilities = byVendor[vendor] ?: defaults
    }
}
