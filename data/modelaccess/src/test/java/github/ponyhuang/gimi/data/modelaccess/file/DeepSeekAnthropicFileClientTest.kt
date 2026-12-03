package github.ponyhuang.gimi.data.modelaccess.file

import github.ponyhuang.gimi.domain.conversation.repository.VendorFileContentResult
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

class DeepSeekAnthropicFileClientTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var client: DeepSeekAnthropicFileClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = DeepSeekAnthropicFileClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun draftFile(name: String = "doc.pdf"): File =
        temporaryFolder.newFile(name).apply { writeBytes(ByteArray(16) { it.toByte() }) }

    private fun request(file: File, mime: String = "application/pdf", displayName: String = file.name) =
        VendorFileUpload(
            mimeType = mime,
            displayName = displayName,
            filePath = file.absolutePath,
        )

    private fun base(): String = server.url("/").toString().trimEnd('/')

    /** 官方基地址不含 /v1：客户端应自动补 v1 段。 */
    private fun fileMetadataBody(): String =
        "{\"type\":\"file\",\"id\":\"file_01\",\"filename\":\"doc.pdf\",\"mime_type\":\"application/pdf\"," +
            "\"size_bytes\":16,\"created_at\":\"2025-04-14T12:00:00Z\",\"downloadable\":false," +
            "\"scope\":{\"type\":\"session\",\"id\":\"sess_1\"}}"

    @Test
    fun deepSeekUploadUsesConfiguredAnthropicBaseAndDocumentPurpose() = runBlocking {
        server.enqueue(MockResponse().setBody(fileMetadataBody()))
        val result = client.upload(
            "deepseek",
            server.url("/relay/anthropic").toString(),
            "key",
            request(draftFile()),
        )
        assertTrue("result=$result", result is VendorFileUploadResult.Uploaded)
        assertEquals(16L, (result as VendorFileUploadResult.Uploaded).bytes)
        assertEquals(1744632000L, result.createdAtEpochSeconds)
        val recorded = server.takeRequest()
        assertEquals("/relay/anthropic/v1/files", recorded.path)
        assertEquals("key", recorded.getHeader("x-api-key"))
        assertEquals("files-api-2025-04-14", recorded.getHeader("anthropic-beta"))
        val body = recorded.body.readUtf8()
        val purposeIndex = body.indexOf("name=\"purpose\"")
        val fileIndex = body.indexOf("name=\"file\"")
        assertTrue("body=$body", purposeIndex in 0 until fileIndex)
        assertTrue(body.contains("rich_layout_recognition"))
    }

    @Test
    fun deepSeekSelectsPurposeFromFileFormat() = runBlocking {
        listOf(
            Triple("notes.txt", "text/plain", "user_data"),
            Triple("doc.pdf", "application/pdf", "rich_layout_recognition"),
            Triple("scan.tiff", "image/tiff", "rich_layout_recognition"),
        ).forEach { (name, mime, expected) ->
            val file = draftFile(name)
            server.enqueue(MockResponse().setBody(fileMetadataBody()))
            val result = client.upload(
                "deepseek", base(), "key", request(file, mime),
            )
            assertTrue(result is VendorFileUploadResult.Uploaded)
            val body = server.takeRequest().body.readUtf8()
            assertTrue("body=$body", body.contains("\r\n$expected\r\n"))
        }
    }

    @Test
    fun deepSeekListUsesAfterIdAndLastIdWhileFileOperationsSendBetaHeader() = runBlocking {
        val endpoint = server.url("/anthropic/v1/").toString()
        server.enqueue(MockResponse().setBody(
            "{\"data\":[{\"id\":\"f1\"}],\"has_more\":true,\"last_id\":\"f1\"}",
        ))
        val listed = client.listFiles("deepseek", endpoint, "key", 2, "f0")
        assertTrue(listed is VendorFileListResult.Success)
        assertEquals("f1", (listed as VendorFileListResult.Success).nextCursor)
        val listRequest = server.takeRequest()
        assertEquals("/anthropic/v1/files?limit=2&after_id=f0", listRequest.path)
        assertEquals("files-api-2025-04-14", listRequest.getHeader("anthropic-beta"))

        server.enqueue(MockResponse().setBody("{\"data\":[],\"has_more\":false,\"last_id\":\"f1\"}"))
        val lastPage = client.listFiles("deepseek", endpoint, "key", null, "f1")
        assertNull((lastPage as VendorFileListResult.Success).nextCursor)
        server.takeRequest()

        server.enqueue(MockResponse().setBody(fileMetadataBody()))
        assertTrue(client.getFile("deepseek", endpoint, "key", "f1") is VendorFileObjectResult.Success)
        server.enqueue(MockResponse().setBody("{\"id\":\"f1\",\"type\":\"file_deleted\"}"))
        client.deleteFile("deepseek", endpoint, "key", "f1")
        repeat(2) {
            assertEquals("files-api-2025-04-14", server.takeRequest().getHeader("anthropic-beta"))
        }
    }

    @Test
    fun contentDownloadIsUnsupportedWithoutSendingRequest() = runBlocking {
        val result = client.getContent("deepseek", base(), "key", "f1")

        assertEquals(VendorFileFailureReason.UNSUPPORTED_VENDOR, (result as VendorFileContentResult.Failure).reason)
        assertEquals(0, server.requestCount)
    }
}
