package github.ponyhuang.gimi.domain.conversation.usecase

import github.ponyhuang.gimi.domain.conversation.model.AttachmentCategory
import github.ponyhuang.gimi.domain.conversation.model.DraftAttachment
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.modelcatalog.model.Model
import github.ponyhuang.gimi.domain.modelcatalog.model.DocumentInputCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.FileIngestMode
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance
import github.ponyhuang.gimi.domain.modelcatalog.model.MultimodalCapabilities
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 附件校验的请求边界与能力限制。 */
class ValidateChatAttachmentsUseCaseTest {
    private val validate = ValidateChatAttachmentsUseCase()
    private val selection = ModelSelection("instance", "connection", "model")
    private val model = Model(
        "model",
        "Model",
        multimodal = MultimodalCapabilities(documentInput = DocumentInputCapability()),
    )
    private val instance = ModelServiceInstance(
        id = "instance", name = "Service", templateId = "openai",
        isEnabled = true, isOfficialToolsEnabled = false, sharedApiKey = "key",
        connections = listOf(
            ServiceConnection(
                id = "connection",
                capability = ServiceCapability.Conversation,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "https://example.com",
                models = listOf(model),
            ),
        ),
    )

    @Test
    fun documentTotalExactlyAtTheLimitIsAcceptedButOneExtraByteIsRejected() {
        val half = 25L * 1024 * 1024
        val first = draft("first.pdf", half)
        val second = draft("second.pdf", half)
        assertNull(validate(selection, listOf(instance), listOf(first, second)))
        assertEquals(ChatAttachmentValidationFailure.DocumentTotalSizeLimitExceeded,
            validate(selection, listOf(instance), listOf(first, second.copy(sizeBytes = half + 1))))
    }

    @Test
    fun unsupportedMimeAndIndividualSizeIdentifyTheOffendingFile() {
        val unsupported = draft("unsupported.bin", 100).copy(mimeType = "application/octet-stream")
        val oversized = draft("oversized.pdf", 50L * 1024 * 1024 + 1)
        for (file in listOf(unsupported, oversized)) {
            assertEquals(ChatAttachmentValidationFailure.UnsupportedOrTooLarge(file.displayName),
                validate(selection, listOf(instance), listOf(file)))
        }
    }

    @Test
    fun modelWithoutDocumentCapabilityRejectsDocuments() {
        val unavailable = model.copy(multimodal = MultimodalCapabilities(documentInput = null))
        val source = instance.copy(
            connections = listOf(
                ServiceConnection(
                    id = "connection",
                    capability = ServiceCapability.Conversation,
                    protocol = ApiProtocol.OpenaiChatcompletions,
                    endpoint = "https://example.com",
                    models = listOf(unavailable),
                ),
            ),
        )
        assertEquals(ChatAttachmentValidationFailure.CategoryUnsupported,
            validate(selection, listOf(source), listOf(draft("a.pdf", 100))))
    }

    @Test
    fun modelDocumentCountLimitIsCheckedBeforeSending() {
        val source = instanceWith(model.copy(multimodal = MultimodalCapabilities(
            documentInput = DocumentInputCapability(ingestMode = FileIngestMode.FILE_REFERENCE, maxFilesPerRequest = 1),
        )))
        val first = draft("first.pdf", 100)
        assertNull(validate(selection, listOf(source), listOf(first)))
        assertEquals(
            ChatAttachmentValidationFailure.DocumentCountLimitExceeded(1),
            validate(selection, listOf(source), listOf(first, draft("second.pdf", 100))),
        )
    }

    @Test
    fun modelWithoutDeclaredVisionStillAcceptsImagesWithDefaultMimes() {
        // fixture 的 model 未声明视觉能力：按「假定支持」放行默认 MIME 内的图片，
        // 不因目录缺模态元数据而拒绝；MIME 之外的类型仍按不支持拦截。
        val image = draft("a.jpg", 100).copy(mimeType = "image/jpeg", category = AttachmentCategory.IMAGE)
        assertNull(validate(selection, listOf(instance), listOf(image)))
        val unsupported = draft("a.bin", 100)
            .copy(mimeType = "application/octet-stream", category = AttachmentCategory.IMAGE)
        assertEquals(ChatAttachmentValidationFailure.UnsupportedOrTooLarge(unsupported.displayName),
            validate(selection, listOf(instance), listOf(unsupported)))
    }

    @Test
    fun pathTextModeAcceptsDocumentsWithoutSizeLimits() {
        val source = instanceWith(pathTextModel())
        assertNull(validate(selection, listOf(source), listOf(draft("big.pdf", 100L * 1024 * 1024))))
        assertNull(validate(
            selection,
            listOf(source),
            listOf(draft("a.pdf", 60L * 1024 * 1024), draft("b.pdf", 60L * 1024 * 1024)),
        ))
    }

    @Test
    fun pathTextModeStillRejectsUnsupportedMime() {
        val unsupported = draft("unsupported.bin", 100).copy(mimeType = "application/octet-stream")
        assertEquals(ChatAttachmentValidationFailure.UnsupportedOrTooLarge(unsupported.displayName),
            validate(selection, listOf(instanceWith(pathTextModel())), listOf(unsupported)))
    }

    @Test
    fun mixedCategoriesAreRejectedBeforeResolvingTheModel() {
        val document = draft("a.pdf", 100)
        val image = document.copy(category = AttachmentCategory.IMAGE)
        assertEquals(ChatAttachmentValidationFailure.MixedCategories,
            validate(selection, emptyList(), listOf(document, image)))
    }

    @Test
    fun missingModelRejectsAttachmentsButEmptyAttachmentsNeedNoCapabilityLookup() {
        assertEquals(ChatAttachmentValidationFailure.ModelUnavailable,
            validate(selection, emptyList(), listOf(draft("a.pdf", 100))))
        assertNull(validate(selection, emptyList(), emptyList()))
    }

    @Test
    fun vendorFileFromAnotherVendorIsRejectedWithItsDisplayName() {
        val foreign = draft("外厂文档.pdf", 100).copy(
            fileId = "file-1", fileVendor = "deepseek",
        )
        assertEquals(
            ChatAttachmentValidationFailure.VendorMismatch("外厂文档.pdf"),
            validate(selection, listOf(instance), listOf(foreign)),
        )
        // 同厂商 file 引用不受影响。
        assertNull(
            validate(
                selection,
                listOf(instance.copy(templateId = "deepseek")),
                listOf(foreign),
            ),
        )
    }

    private fun draft(name: String, sizeBytes: Long) = DraftAttachment(
        reference = "/drafts/$name", displayName = name, mimeType = "application/pdf",
        sizeBytes = sizeBytes, category = AttachmentCategory.DOCUMENT,
    )

    /** 开关关闭时能力推导（withDerivedUploadCapabilities）产出的形态：PATH_TEXT 且无内联限额。 */
    private fun pathTextModel() = model.copy(multimodal = MultimodalCapabilities(
        documentInput = DocumentInputCapability(
            ingestMode = FileIngestMode.PATH_TEXT,
            maxInlineBytes = null,
        ),
    ))

    private fun instanceWith(model: Model) = instance.copy(
        connections = listOf(
            ServiceConnection(
                id = "connection",
                capability = ServiceCapability.Conversation,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "https://example.com",
                models = listOf(model),
            ),
        ),
    )
}
