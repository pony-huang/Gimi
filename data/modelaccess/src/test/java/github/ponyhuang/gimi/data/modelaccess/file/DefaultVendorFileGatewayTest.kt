package github.ponyhuang.gimi.data.modelaccess.file

import github.ponyhuang.gimi.domain.conversation.repository.UploadedFileEntry
import github.ponyhuang.gimi.domain.conversation.repository.UploadedFileRegistry
import github.ponyhuang.gimi.domain.conversation.repository.uploadedFileScope
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileContentResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileDeleteResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileFailureReason
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileListResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileObjectResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUpload
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUploadResult
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 网关按连接协议选择客户端、透传端点与删除后的注册表联动。
 */
class DefaultVendorFileGatewayTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder(File("."))

    private class RecordingClient(override val protocol: FileProtocol) : FileProtocolClient {
        val uploads = mutableListOf<String>()
        val deletes = mutableListOf<String>()
        val endpoints = mutableListOf<String>()

        /** 厂商独占客户端测试时注入 vendor；通用客户端保持默认 null。 */
        var boundVendor: String? = null
        override val vendor: String? get() = boundVendor

        override suspend fun upload(
            vendor: String,
            endpoint: String,
            apiKey: String,
            request: VendorFileUpload,
        ): VendorFileUploadResult {
            uploads += vendor
            endpoints += endpoint
            return VendorFileUploadResult.Uploaded(fileId = "$protocol-id", bytes = 1L, createdAtEpochSeconds = 0L)
        }

        override suspend fun listFiles(
            vendor: String,
            endpoint: String,
            apiKey: String,
            limit: Int?,
            cursor: String?,
        ): VendorFileListResult {
            endpoints += endpoint
            return VendorFileListResult.Success(files = emptyList())
        }

        override suspend fun getFile(
            vendor: String,
            endpoint: String,
            apiKey: String,
            fileId: String,
        ): VendorFileObjectResult {
            endpoints += endpoint
            return VendorFileObjectResult.Failure(VendorFileFailureReason.NOT_FOUND)
        }

        override suspend fun deleteFile(
            vendor: String,
            endpoint: String,
            apiKey: String,
            fileId: String,
        ): VendorFileDeleteResult {
            deletes += fileId
            endpoints += endpoint
            return VendorFileDeleteResult.Success(fileId = fileId, deleted = true)
        }

        override suspend fun getContent(
            vendor: String,
            endpoint: String,
            apiKey: String,
            fileId: String,
        ): VendorFileContentResult {
            endpoints += endpoint
            return VendorFileContentResult.Failure(VendorFileFailureReason.NOT_FOUND)
        }
    }

    private class RecordingRegistry : UploadedFileRegistry {
        val removed = mutableListOf<Triple<String, String, String>>()
        override suspend fun record(entry: github.ponyhuang.gimi.domain.conversation.repository.UploadedFileEntry) = Unit
        override fun entriesFor(vendor: String, connectionScope: String) = kotlinx.coroutines.flow.flowOf(emptyList<github.ponyhuang.gimi.domain.conversation.repository.UploadedFileEntry>())
        override suspend fun localPathFor(vendor: String, fileId: String): String? = null
        override suspend fun bindLocalFile(vendor: String, fileId: String, localPath: String) = Unit
        override suspend fun remove(vendor: String, fileId: String, connectionScope: String) {
            removed += Triple(vendor, fileId, connectionScope)
        }

        override suspend fun reconcile(additions: List<UploadedFileEntry>, stale: List<UploadedFileEntry>) = Unit

        override suspend fun extractedTextFor(vendor: String, fileId: String): String? = null

        override suspend fun bindExtractedText(vendor: String, fileId: String, text: String) = Unit
    }

    private val openAiClient = RecordingClient(FileProtocol.OPENAI_COMPATIBLE)
    private val claudeClient = RecordingClient(FileProtocol.ANTHROPIC)
    private val registry = RecordingRegistry()
    private val gateway = DefaultVendorFileGateway(setOf(openAiClient, claudeClient), registry)

    private fun uploadRequest() = VendorFileUpload(
        mimeType = "application/pdf",
        displayName = "doc.pdf",
        // 每次调用建新文件：同一测试内多次 upload 不与 TemporaryFolder 重名。
        filePath = File.createTempFile("doc-", ".pdf", File(temporaryFolder.root, "drafts").apply { mkdirs() }).absolutePath,
    )

    @Test
    fun genericRouteUsesConnectionProtocolForEveryOperation() = runBlocking {
        val endpoint = "https://relay.example.com/custom/anthropic"
        listOf("openai", "future-vendor").forEach { vendor ->
            gateway.upload(vendor, ApiProtocol.Anthropic, endpoint, "key", uploadRequest())
            gateway.listFiles(vendor, ApiProtocol.Anthropic, endpoint, "key", 20, "f0")
            gateway.getFile(vendor, ApiProtocol.Anthropic, endpoint, "key", "f1")
            gateway.deleteFile(vendor, ApiProtocol.Anthropic, endpoint, "key", "f1")
            gateway.getContent(vendor, ApiProtocol.Anthropic, endpoint, "key", "f1")
        }
        assertEquals(listOf("openai", "future-vendor"), claudeClient.uploads)
        assertEquals(List(10) { endpoint }, claudeClient.endpoints)
        assertTrue(openAiClient.endpoints.isEmpty())
    }

    @Test
    fun deepSeekDispatchesToDedicatedClientsForBothProtocols() = runBlocking {
        val deepSeekOpenAi = RecordingClient(FileProtocol.OPENAI_COMPATIBLE).apply { boundVendor = "deepseek" }
        val deepSeekAnthropic = RecordingClient(FileProtocol.ANTHROPIC).apply { boundVendor = "deepseek" }
        val gateway = DefaultVendorFileGateway(
            setOf(openAiClient, claudeClient, deepSeekOpenAi, deepSeekAnthropic),
            registry,
        )
        val endpoint = "https://api.deepseek.com/relay"

        gateway.upload("deepseek", ApiProtocol.Anthropic, endpoint, "key", uploadRequest())
        gateway.upload("deepseek", ApiProtocol.OpenaiChatcompletions, endpoint, "key", uploadRequest())

        assertEquals(listOf(endpoint), deepSeekAnthropic.endpoints)
        assertEquals(listOf(endpoint), deepSeekOpenAi.endpoints)
        assertTrue(openAiClient.endpoints.isEmpty() && claudeClient.endpoints.isEmpty())
    }

    @Test
    fun unsupportedProtocolFailsWithoutTouchingClients() = runBlocking {
        val result = gateway.upload("deepseek", ApiProtocol.Gemini, "https://example.com", "key", uploadRequest())
        assertEquals(VendorFileFailureReason.UNSUPPORTED_VENDOR, (result as VendorFileUploadResult.Failure).reason)
        assertTrue(openAiClient.endpoints.isEmpty() && claudeClient.endpoints.isEmpty())
    }

    @Test
    fun missingProtocolClientFailsWithoutUsingAnotherClient() = runBlocking {
        val incompleteGateway = DefaultVendorFileGateway(setOf(openAiClient), registry)
        val result = incompleteGateway.upload("deepseek", ApiProtocol.Anthropic, "https://example.com", "key", uploadRequest())
        assertEquals(VendorFileFailureReason.UNSUPPORTED_VENDOR, (result as VendorFileUploadResult.Failure).reason)
        assertTrue(openAiClient.endpoints.isEmpty())
    }

    @Test
    fun successfulDeleteRemovesRegistryEntry() = runBlocking {
        val result = gateway.deleteFile("deepseek", ApiProtocol.Anthropic, "https://example.com", "key", "f1")
        assertTrue(result is VendorFileDeleteResult.Success)
        val scope = uploadedFileScope(ApiProtocol.Anthropic, "https://example.com", "key")
        assertEquals(listOf(Triple("deepseek", "f1", scope)), registry.removed)
        assertEquals(listOf("f1"), claudeClient.deletes)
    }

    @Test
    fun vendorExclusiveClientWinsOverProtocolFallbackAndOtherVendorsFallBack() = runBlocking {
        // Kimi 独占客户端：同协议族内精确匹配优先于协议回落客户端。
        val kimiClient = RecordingClient(FileProtocol.OPENAI_COMPATIBLE).apply { boundVendor = "kimi" }
        val mixedGateway = DefaultVendorFileGateway(setOf(openAiClient, kimiClient), registry)
        mixedGateway.upload("kimi", ApiProtocol.OpenaiChatcompletions, "https://api.moonshot.cn/v1", "key", uploadRequest())
        // 其他厂商仍走协议族通用客户端，行为不变。
        mixedGateway.upload("deepseek", ApiProtocol.OpenaiChatcompletions, "https://example.com", "key", uploadRequest())
        assertEquals(listOf("kimi"), kimiClient.uploads)
        assertEquals(listOf("deepseek"), openAiClient.uploads)
    }

    @Test
    fun dedicatedVendorFallsBackToGenericClientForOtherProtocol() = runBlocking {
        val qwen = RecordingClient(FileProtocol.OPENAI_COMPATIBLE).apply { boundVendor = "qwen" }
        val gateway = DefaultVendorFileGateway(setOf(qwen, claudeClient), registry)

        val openAiResult = gateway.listFiles("qwen", ApiProtocol.OpenaiChatcompletions, "https://example.com", "key")
        val anthropicResult = gateway.listFiles("qwen", ApiProtocol.Anthropic, "https://example.com", "key")

        assertTrue(openAiResult is VendorFileListResult.Success)
        assertTrue(anthropicResult is VendorFileListResult.Success)
        assertEquals(listOf("https://example.com"), qwen.endpoints)
        assertEquals(listOf("https://example.com"), claudeClient.endpoints)
    }

    @Test
    fun duplicateVendorProtocolRegistrationsAreRejected() {
        // 两个不同实例占用同一 (vendor, protocol) 键，Set 不会去重，require 才会触发。
        val kimiA = RecordingClient(FileProtocol.OPENAI_COMPATIBLE).apply { boundVendor = "kimi" }
        val kimiB = RecordingClient(FileProtocol.OPENAI_COMPATIBLE).apply { boundVendor = "kimi" }
        try {
            DefaultVendorFileGateway(setOf(openAiClient, kimiA, kimiB), registry)
            throw AssertionError("duplicate (vendor, protocol) registration must fail")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("vendor"))
        }
    }
}
