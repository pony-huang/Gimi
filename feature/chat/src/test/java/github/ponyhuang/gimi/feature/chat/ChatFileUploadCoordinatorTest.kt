package github.ponyhuang.gimi.feature.chat

import github.ponyhuang.gimi.domain.conversation.model.AttachmentCategory
import github.ponyhuang.gimi.domain.conversation.model.DraftAttachment
import github.ponyhuang.gimi.domain.conversation.repository.UploadedFileRegistry
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileContentResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileDeleteResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileGateway
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUploadResult
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.modelcatalog.model.FileIngestMode
import github.ponyhuang.gimi.domain.modelcatalog.model.Model
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.modelcatalog.model.ResolvedServiceConnection
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatFileUploadCoordinatorTest {
    @get:Rule val temp = TemporaryFolder()

    private val selection = ModelSelection("kimi-instance", "chat", "kimi-model")
    private val connection = ResolvedServiceConnection(
        instanceId = "kimi-instance",
        templateId = "kimi",
        connectionId = "chat",
        capability = ServiceCapability.Conversation,
        protocol = ApiProtocol.OpenaiChatcompletions,
        endpoint = "https://kimi.test/v1",
        apiKey = "test-key",
        workspaceId = null,
        model = Model(id = "kimi-model", name = "Kimi"),
    )
    private val gateway = mockk<VendorFileGateway> {
        coEvery { upload(any(), any(), any(), any(), any()) } returns
            VendorFileUploadResult.Uploaded("remote-id", 12L, 1L)
    }
    private val registry = mockk<UploadedFileRegistry>(relaxUnitFun = true)

    @Test
    fun documentUsesIndependentLocalReferenceAfterRemoteCleanup() = runTest {
        val markdown = temp.newFile("content.md").apply { writeText("# Document") }
        coEvery { gateway.getContent(any(), any(), any(), any(), "remote-id") } returns
            VendorFileContentResult.Success("remote-id", markdown.absolutePath, bytes = markdown.length())
        coEvery { gateway.deleteFile(any(), any(), any(), any(), "remote-id") } returns
            VendorFileDeleteResult.Success("remote-id", deleted = true)

        val ready = coordinator(this).awaitUpload(
            draft("report.pdf", "application/pdf", AttachmentCategory.DOCUMENT),
            selection,
        ) as DraftUploadState.Ready

        assertNotEquals("remote-id", ready.fileId)
        coVerifyOrder {
            registry.bindExtractedText("kimi", ready.fileId, "# Document")
            gateway.deleteFile("kimi", connection.protocol, connection.endpoint, "test-key", "remote-id")
        }
    }

    @Test
    fun videoKeepsRemoteReferenceWithoutRequestingDocumentContent() = runTest {
        val ready = coordinator(this).awaitUpload(
            draft("clip.mp4", "video/mp4", AttachmentCategory.VIDEO),
            selection,
        ) as DraftUploadState.Ready

        assertEquals("remote-id", ready.fileId)
        coVerify(exactly = 0) { gateway.getContent(any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { gateway.deleteFile(any(), any(), any(), any(), any()) }
    }

    private fun coordinator(scope: CoroutineScope) = ChatFileUploadCoordinator(
        scope = scope,
        gateway = gateway,
        registry = registry,
        resolveConnection = { connection },
        isFileUploadEnabled = { true },
        documentIngestMode = { FileIngestMode.EXTRACTED_TEXT },
    )

    private fun draft(name: String, mimeType: String, category: AttachmentCategory) = DraftAttachment(
        reference = temp.newFile(name).absolutePath,
        displayName = name,
        mimeType = mimeType,
        sizeBytes = 12L,
        category = category,
    )
}
