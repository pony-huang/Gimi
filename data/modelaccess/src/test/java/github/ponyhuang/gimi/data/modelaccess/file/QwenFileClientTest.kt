package github.ponyhuang.gimi.data.modelaccess.file

import github.ponyhuang.gimi.domain.conversation.repository.VendorFileContentResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileFailureReason
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileListResult
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUpload
import github.ponyhuang.gimi.domain.conversation.repository.VendorFileUploadResult
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QwenFileClientTest {
    @get:Rule val server = MockWebServer()
    @get:Rule val temp = TemporaryFolder()
    private val client = QwenFileClient()

    @Test
    fun qwenDocumentUploadsUseFileExtractOnTheConfiguredEndpoint() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"id":"file-fe-1","bytes":8}"""))
        val result = client.upload(
            "qwen", "${base()}/compatible-mode/v1", "qwen-key", request(draftFile()),
        )
        assertTrue(result is VendorFileUploadResult.Uploaded)
        val recorded = server.takeRequest()
        assertEquals("/compatible-mode/v1/files", recorded.path)
        assertEquals("Bearer qwen-key", recorded.getHeader("Authorization"))
        assertTrue(recorded.body.readUtf8().contains("file-extract"))
    }

    @Test
    fun qwenListsOnlyDocumentUploadsAndUsesTheLastIdAsCursor() = runBlocking {
        server.enqueue(MockResponse().setBody(
            """{"data":[{"id":"file-fe-last","filename":"guide.pdf"}],"has_more":true}""",
        ))
        val response = client.listFiles("qwen", base(), "key", 10, "file-fe-previous")
        assertTrue(response is VendorFileListResult.Success)
        assertEquals("file-fe-last", (response as VendorFileListResult.Success).nextCursor)
        val url = server.takeRequest().requestUrl!!
        assertEquals("file-extract", url.queryParameter("purpose"))
        assertEquals("file-fe-previous", url.queryParameter("after"))
    }

    @Test
    fun incompletePageFailsRatherThanEndingTheSnapshot() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":[],"has_more":true}"""))

        val result = client.listFiles("qwen", base(), "key", null, null)

        assertTrue(result is VendorFileListResult.Failure)
    }

    @Test
    fun contentDownloadIsUnsupportedWithoutSendingRequest() = runBlocking {
        val result = client.getContent("qwen", base(), "key", "file-fe-1")

        assertEquals(VendorFileFailureReason.UNSUPPORTED_VENDOR, (result as VendorFileContentResult.Failure).reason)
        assertEquals(0, server.requestCount)
    }

    private fun base() = server.url("/").toString().trimEnd('/')

    private fun draftFile() = temp.newFile("draft.pdf").apply { writeText("document") }

    private fun request(file: File) = VendorFileUpload("application/pdf", "report.pdf", file.absolutePath)
}
