package github.ponyhuang.gimi.data.modelaccess.file

import github.ponyhuang.gimi.domain.conversation.repository.VendorFileFailureReason
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUpload
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUploadResult
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DeepSeekOpenAiFileClientTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var client: DeepSeekOpenAiFileClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = DeepSeekOpenAiFileClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun draftFile(name: String = "doc.pdf"): File =
        temporaryFolder.newFile(name).apply { writeBytes(ByteArray(16) { it.toByte() }) }

    private fun request(
        file: File,
        mime: String = "application/pdf",
        displayName: String = file.name,
    ) = VendorFileUpload(
        mimeType = mime,
        displayName = displayName,
        filePath = file.absolutePath,
    )

    private fun success(): MockResponse = MockResponse().setHeader("Content-Type", "application/json")
        .setBody("{\"id\":\"file-1\",\"bytes\":16,\"created_at\":1700000000}")

    private fun base(): String = server.url("/").toString().trimEnd('/')

    @Test
    fun successCarriesPurposeBeforeFileAndReturnsParsedFields() = runBlocking {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setBody(
                "{\"id\":\"file-abc\",\"object\":\"file\",\"bytes\":16,\"created_at\":1700000000," +
                    "\"filename\":\"doc.pdf\",\"purpose\":\"rich_layout_recognition\"}",
            ),
        )
        val result = client.upload("deepseek", base(), "key", request(draftFile()))
        assertTrue("result=$result", result is VendorFileUploadResult.Uploaded)
        result as VendorFileUploadResult.Uploaded
        assertEquals("file-abc", result.fileId)
        assertEquals(16L, result.bytes)
        assertEquals(1700000000L, result.createdAtEpochSeconds)

        val recorded = server.takeRequest()
        assertEquals("/files", recorded.path)
        assertEquals("Bearer key", recorded.getHeader("Authorization"))
        assertTrue(
            "File uploads require multipart/form-data",
            recorded.getHeader("Content-Type").orEmpty().startsWith("multipart/form-data; boundary="),
        )
        // 厂商要求 purpose 字段先于 file 字段。
        val body = recorded.body.readUtf8()
        val purposeIndex = body.indexOf("name=\"purpose\"")
        val fileIndex = body.indexOf("name=\"file\"")
        assertTrue("purpose=$purposeIndex file=$fileIndex", purposeIndex in 0 until fileIndex)
        assertTrue(body.contains("rich_layout_recognition"))
    }

    @Test
    fun deepSeekLayoutMimeMapsToRichLayoutRecognitionAndOthersToUserData() = runBlocking {
        server.enqueue(success())
        client.upload("deepseek", base(), "key", request(draftFile("a.csv"), "text/csv"))
        assertTrue(server.takeRequest().body.readUtf8().contains("user_data"))
    }

    @Test
    fun deepSeekDetectsPdfContentWhenReportedMimeIsGeneric() = runBlocking {
        server.enqueue(success())
        val file = draftFile("attachment").apply { writeText("%PDF-1.7\n") }
        val result = client.upload("deepseek", base(), "key", request(file, "application/octet-stream"))
        assertTrue(result is VendorFileUploadResult.Uploaded)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("\r\nrich_layout_recognition\r\n"))
        assertTrue(body.contains("Content-Type: application/pdf"))
    }

    @Test
    fun deepSeekRejectsUnsupportedBinaryWithoutSendingRequest() = runBlocking {
        server.enqueue(success())
        val result = client.upload("deepseek", base(), "key", request(draftFile("blob.bin"), mime = "application/octet-stream"))
        assertEquals(VendorFileFailureReason.UNSUPPORTED_FORMAT, (result as VendorFileUploadResult.Failure).reason)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun supportedMimeHintCanBeCorrectedByDeepSeekWithoutChangingOpenAi() = runBlocking {
        val pdf = draftFile().apply { writeText("%PDF-1.7") }
        val descriptor = request(pdf, "text/plain")
        server.enqueue(success())
        server.enqueue(success())

        val deepSeek = client.upload("deepseek", base(), "key", descriptor)
        assertEquals("application/pdf", (deepSeek as VendorFileUploadResult.Uploaded).resolvedMimeType)
        assertTrue(server.takeRequest().body.readUtf8().contains("rich_layout_recognition"))

        val openAi = OpenAiProtocolFileClient(temporaryFolder.root).upload("openai", base(), "key", descriptor)
        assertTrue(openAi is VendorFileUploadResult.Uploaded)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("user_data"))
        assertTrue(body.contains("Content-Type: text/plain"))
    }

}
