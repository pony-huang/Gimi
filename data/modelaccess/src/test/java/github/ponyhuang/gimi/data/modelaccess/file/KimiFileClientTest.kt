package github.ponyhuang.gimi.data.modelaccess.file

import github.ponyhuang.gimi.domain.conversation.model.AttachmentCategory
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileContentResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileDeleteResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileFailureReason
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileListResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileObjectResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUpload
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUploadResult
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Kimi Files 客户端（OpenAI 兼容协议族内的厂商独立实现）：purpose 映射（file-extract/video、
 * 图片拒绝）、multipart 字段顺序、非 ASCII 文件名、100 MiB 预检与 400 超限识别、
 * 全量列表无游标、Markdown 内容落盘与删除语义。
 */
class KimiFileClientTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder(File("."))

    private lateinit var server: MockWebServer
    private lateinit var client: KimiFileClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = KimiFileClient(temporaryFolder.newFolder("downloads"))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun draftFile(name: String = "doc.pdf", content: ByteArray = ByteArray(16) { it.toByte() }): File =
        temporaryFolder.newFile(name).apply { writeBytes(content) }

    private fun request(
        file: File,
        mime: String = "application/pdf",
        displayName: String = file.name,
        category: AttachmentCategory? = AttachmentCategory.DOCUMENT,
    ) = VendorFileUpload(
        mimeType = mime,
        displayName = displayName,
        filePath = file.absolutePath,
        categoryHint = category,
    )

    private fun success(): MockResponse = MockResponse().setHeader("Content-Type", "application/json")
        .setBody("{\"id\":\"file-1\",\"object\":\"file\",\"bytes\":16,\"created_at\":1700000000}")

    private fun base(): String = server.url("/").toString().trimEnd('/')

    @Test
    fun vendorIsKimiOnOpenAiCompatibleProtocol() {
        assertEquals("kimi", client.vendor)
        assertEquals(FileProtocol.OPENAI_COMPATIBLE, client.protocol)
    }

    @Test
    fun documentUploadSendsFileExtractPurposeBeforeFile() = runBlocking {
        server.enqueue(success())
        val result = client.upload("kimi", base(), "key", request(draftFile()))
        assertTrue("result=$result", result is VendorFileUploadResult.Uploaded)
        result as VendorFileUploadResult.Uploaded
        assertEquals("file-1", result.fileId)
        assertEquals(16L, result.bytes)
        assertEquals(1700000000L, result.createdAtEpochSeconds)
        assertTrue(result.requiresDocumentReference)

        val recorded = server.takeRequest()
        assertEquals("/files", recorded.path)
        assertEquals("Bearer key", recorded.getHeader("Authorization"))
        assertTrue(
            "File uploads require multipart/form-data",
            recorded.getHeader("Content-Type").orEmpty().startsWith("multipart/form-data; boundary="),
        )
        // purpose 字段必须先于 file 字段。
        val body = recorded.body.readUtf8()
        val purposeIndex = body.indexOf("name=\"purpose\"")
        val fileIndex = body.indexOf("name=\"file\"")
        assertTrue("purpose=$purposeIndex file=$fileIndex", purposeIndex in 0 until fileIndex)
        assertTrue(body.contains("file-extract"))
    }

    @Test
    fun videoUploadSendsVideoPurposeAndKeepsNativeCategory() = runBlocking {
        server.enqueue(success())
        val result = client.upload(
            "kimi", base(), "key",
            request(draftFile("clip.mp4"), "video/mp4", category = AttachmentCategory.VIDEO),
        )
        assertTrue("result=$result", result is VendorFileUploadResult.Uploaded)
        result as VendorFileUploadResult.Uploaded
        assertFalse(result.requiresDocumentReference)
        assertTrue(server.takeRequest().body.readUtf8().contains("video"))
    }

    @Test
    fun imagesAreRejectedBeforeAnyNetworkCall() = runBlocking {
        val result = client.upload(
            "kimi", base(), "key",
            request(draftFile("pic.png"), "image/png", category = AttachmentCategory.IMAGE),
        )
        assertTrue(result is VendorFileUploadResult.Failure)
        assertEquals(VendorFileFailureReason.UNSUPPORTED_FORMAT, (result as VendorFileUploadResult.Failure).reason)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun unsupportedFormatsAreRejectedWithoutNetwork() = runBlocking {
        val result = client.upload("kimi", base(), "key", request(draftFile("blob.bin"), "application/octet-stream"))
        assertTrue(result is VendorFileUploadResult.Failure)
        assertEquals(VendorFileFailureReason.UNSUPPORTED_FORMAT, (result as VendorFileUploadResult.Failure).reason)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun oversizeFilesFailLocallyAsTooLarge() = runBlocking {
        // 超过 100 MiB 上限的文件在本地预检即失败，不发网络请求。
        val big = draftFile("big.pdf", content = ByteArray((KimiFilesPolicy.MAX_UPLOAD_BYTES + 1).toInt()))
        val result = client.upload("kimi", base(), "key", request(big))
        assertTrue("result=$result", result is VendorFileUploadResult.Failure)
        assertEquals(VendorFileFailureReason.TOO_LARGE, (result as VendorFileUploadResult.Failure).reason)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun chineseDisplayNameIsSanitizedInMultipartHeader() = runBlocking {
        server.enqueue(success())
        val result = client.upload(
            "kimi", base(), "key",
            request(draftFile("doc.pdf"), displayName = "季度财报.pdf"),
        )
        assertTrue("result=$result", result is VendorFileUploadResult.Uploaded)
        val body = server.takeRequest().body.readUtf8()
        assertFalse("body=$body", body.contains("季度"))
        assertTrue(body.contains(".pdf"))
    }

    @Test
    fun oversize400ErrorBodyIsMappedToTooLarge() = runBlocking {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setResponseCode(400)
                .setBody("""{"error":{"message":"File size 150 MiB exceeds the 100 MiB limit","type":"invalid_request_error"}}"""),
        )
        val result = client.upload("kimi", base(), "key", request(draftFile()))
        assertTrue(result is VendorFileUploadResult.Failure)
        assertEquals(VendorFileFailureReason.TOO_LARGE, (result as VendorFileUploadResult.Failure).reason)
    }

    @Test
    fun other400ErrorsRemainVendorErrors() = runBlocking {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setResponseCode(400)
                .setBody("""{"error":{"message":"invalid purpose","type":"invalid_request_error"}}"""),
        )
        val result = client.upload("kimi", base(), "key", request(draftFile()))
        assertTrue(result is VendorFileUploadResult.Failure)
        assertEquals(VendorFileFailureReason.VENDOR_ERROR, (result as VendorFileUploadResult.Failure).reason)
    }

    @Test
    fun listReturnsFullCompatDataWithoutCursor() = runBlocking {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setBody(
                "{\"object\":\"list\",\"data\":[" +
                    "{\"id\":\"file-a\",\"object\":\"file\",\"bytes\":10,\"created_at\":1700000001,\"filename\":\"a.pdf\"}," +
                    "{\"id\":\"file-b\",\"object\":\"file\",\"bytes\":20,\"created_at\":1700000002,\"filename\":\"b.txt\"}" +
                    "]}",
            ),
        )
        val result = client.listFiles("kimi", base(), "key", limit = 5, cursor = "ignored")
        assertTrue("result=$result", result is VendorFileListResult.Success)
        result as VendorFileListResult.Success
        assertEquals(listOf("file-a", "file-b"), result.files.map { it.id })
        assertEquals(10L, result.files.first().sizeBytes)
        // 兼容格式全量返回，无游标分页。
        assertNull(result.nextCursor)
        val recorded = server.takeRequest()
        assertEquals("/files", recorded.path)
        assertFalse(recorded.path.orEmpty().contains("limit"))
        assertFalse(recorded.path.orEmpty().contains("after"))
    }

    @Test
    fun getFileMapsCompatFieldsAndKeepsRawPayload() = runBlocking {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setBody(
                "{\"id\":\"file-a\",\"object\":\"file\",\"bytes\":10,\"created_at\":1700000001," +
                    "\"filename\":\"a.pdf\",\"purpose\":\"file-extract\",\"status\":\"ok\"}",
            ),
        )
        val result = client.getFile("kimi", base(), "key", "file-a")
        assertTrue("result=$result", result is VendorFileObjectResult.Success)
        result as VendorFileObjectResult.Success
        assertEquals(10L, result.file.sizeBytes)
        assertEquals(1700000001L, result.file.createdAtEpochSeconds)
        assertEquals("file-extract", result.file.raw?.get("purpose")?.toString()?.trim('"'))
    }

    @Test
    fun getNotFoundMapsToNotFound() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("{}"))
        val result = client.getFile("kimi", base(), "key", "missing")
        assertTrue(result is VendorFileObjectResult.Failure)
        assertEquals(VendorFileFailureReason.NOT_FOUND, (result as VendorFileObjectResult.Failure).reason)
    }

    @Test
    fun deleteRequiresExplicitDeletedFlag() = runBlocking {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json")
                .setBody("{\"id\":\"file-1\",\"object\":\"file\",\"deleted\":true}"),
        )
        val result = client.deleteFile("kimi", base(), "key", "file-1")
        assertTrue(result is VendorFileDeleteResult.Success)
        assertEquals("/files/file-1", server.takeRequest().path)

        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json")
                .setBody("{\"id\":\"file-1\",\"object\":\"file\"}"),
        )
        val malformed = client.deleteFile("kimi", base(), "key", "file-1")
        assertTrue(malformed is VendorFileDeleteResult.Failure)
    }

    @Test
    fun contentEndpointPersistsMarkdownTextToTempFile() = runBlocking {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/plain").setBody("# 提取结果\n\n- 要点一\n- **要点二**\n"),
        )
        val result = client.getContent("kimi", base(), "key", "file-1")
        assertTrue("result=$result", result is VendorFileContentResult.Success)
        result as VendorFileContentResult.Success
        val text = File(result.localPath).readText()
        assertTrue(text.contains("# 提取结果"))
        assertTrue(text.contains("**要点二**"))
        assertEquals("text/plain", result.mimeType)
        File(result.localPath).delete()
        assertEquals("/files/file-1/content", server.takeRequest().path)
    }

    @Test
    fun contentNotFoundMapsToNotFound() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("{}"))
        val result = client.getContent("kimi", base(), "key", "missing")
        assertTrue(result is VendorFileContentResult.Failure)
        assertEquals(VendorFileFailureReason.NOT_FOUND, (result as VendorFileContentResult.Failure).reason)
    }
}
