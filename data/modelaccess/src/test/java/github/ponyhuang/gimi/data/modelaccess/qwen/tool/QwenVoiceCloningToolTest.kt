package github.ponyhuang.gimi.data.modelaccess.qwen.tool

import com.google.adk.kt.tools.FunctionTool
import com.google.adk.kt.tools.ToolContext
import github.ponyhuang.gimi.data.modelaccess.VendorLocalToolBinder
import github.ponyhuang.gimi.data.modelaccess.shared.cannedClient
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolSupport
import io.mockk.mockk
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QwenVoiceCloningToolTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context = mockk<ToolContext>(relaxed = true)
    private val requests = mutableListOf<Request>()

    @Test
    fun createsNativeVoiceWithWorkspaceAudioAndTheQwenConversationKey() = runTest {
        val workspace = temp.newFolder()
        File(workspace, "sample.wav").writeBytes(byteArrayOf(1, 2, 3))
        val tool = tools(workspace, """{"output":{"voice_id":"new-id"},"request_id":"q-1"}""").first()

        val result = tool.execute(context, cloneArgs()) as Map<*, *>

        assertEquals("new-id", result["voice_id"])
        assertEquals("qwen-audio-3.1-tts-plus", result["target_model"])
        val request = requests.single()
        assertEquals("https://maas.qianwenaiapi.com/api/v1/services/audio/tts/customization", request.url.toString())
        assertEquals("Bearer qwen-test-key", request.header("Authorization"))
        assertEquals(Json.parseToJsonElement("""{
            "model":"voice-enrollment","input":{"action":"create_voice",
            "target_model":"qwen-audio-3.1-tts-plus","prefix":"host1","audio":"data:audio/wav;base64,AQID"}
        }"""), request.jsonBody())
    }

    @Test
    fun rejectsThirdPartyModelsAndPathsOutsideTheWorkspaceBeforeMakingRequests() = runTest {
        val workspace = temp.newFolder()
        val outside = temp.newFile("outside.wav").apply { writeBytes(byteArrayOf(1)) }
        val tool = tools(workspace, "{}").first()

        for (model in listOf("MiniMax/speech-2.8-hd", "kinimax", "thirdparty/qwen-audio-3.1-tts-plus")) {
            val result = tool.execute(context, cloneArgs() + ("target_model" to model)) as Map<*, *>
            assertTrue(result.containsKey("error"))
        }
        val result = tool.execute(context, cloneArgs() + ("audio_path" to outside.absolutePath)) as Map<*, *>
        assertTrue(result.containsKey("error"))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun listsOnlySupportedNativeVoicesAndPreservesDeploymentStatus() = runTest {
        val tool = tools(temp.newFolder(), """{"output":{"voice_list":[
          {"voice_id":"native-id","target_model":"qwen-audio-3.1-realtime-plus","status":"DEPLOYING"},
          {"voice_id":"other-id","target_model":"MiniMax/speech-2.8-hd","status":"OK"}
        ]}}""").last()

        val result = tool.execute(context, mapOf("page_index" to 2)) as Map<*, *>

        assertEquals(listOf(mapOf(
            "voice_id" to "native-id", "target_model" to "qwen-audio-3.1-realtime-plus", "status" to "DEPLOYING",
        )), result["voices"])
        val input = requests.single().jsonBody()["input"]!!.jsonObject
        assertEquals(Json.parseToJsonElement("""{"action":"list_voice","page_index":2,"page_size":20}"""), input)
    }

    @Test
    fun previewFailureKeepsTheCreatedVoiceIdAndDoesNotRepeatSynthesis() = runBlocking {
        val workspace = temp.newFolder()
        File(workspace, "sample.wav").writeBytes(byteArrayOf(1))
        val responses = ArrayDeque(listOf(
            200 to """{"output":{"voice_id":"new-id"}}""",
            200 to """{"output":{"status":"DEPLOYING"}}""",
            200 to """{"output":{"status":"OK"}}""",
            503 to """{"code":"ServiceUnavailable","message":"sensitive response body"}""",
        ))
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.add(chain.request())
            val (code, body) = responses.removeFirst()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("test")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val tool = tools(workspace, client).first()

        val result = tool.execute(context, cloneArgs() + ("preview_text" to "Hello")) as Map<*, *>

        assertEquals("new-id", result["voice_id"])
        assertEquals("Qwen request failed (HTTP 503, ServiceUnavailable)", result["preview_error"])
        assertEquals(4, requests.size)
        assertEquals("/api/v1/services/audio/tts/SpeechSynthesizer", requests.last().url.encodedPath)
        assertEquals(Json.parseToJsonElement("""{
            "model":"qwen-audio-3.1-tts-plus","input":{"text":"Hello","voice":"new-id","format":"mp3"}
        }"""), requests.last().jsonBody())
    }

    @Test
    fun cancellationRemainsCancellationInsteadOfReturningAToolError() = runTest {
        val started = CompletableDeferred<okhttp3.Call>()
        val release = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            started.complete(chain.call())
            release.await(5, TimeUnit.SECONDS)
            throw IOException("connection closed")
        }.build()
        val tool = tools(temp.newFolder(), client).last()
        val job = launch { tool.execute(context, emptyMap()) }
        try {
            val call = started.await()
            job.cancelAndJoin()
            assertTrue(job.isCancelled)
            assertTrue(call.isCanceled())
        } finally {
            release.countDown()
        }
    }

    private fun tools(workspace: File, body: String): List<FunctionTool> =
        tools(workspace, cannedClient(200, body) { requests.add(it) })

    private fun tools(workspace: File, client: OkHttpClient): List<FunctionTool> {
        val spec = OfficialToolSupport().all.single { it.toolId == "qwen_voice_cloning" }
        val binder = VendorLocalToolBinder(client, { workspace }, null)
        return binder.createTools(spec, "qwen-test-key", "https://maas.qianwenaiapi.com/apps/anthropic")!!
            .filterIsInstance<FunctionTool>()
    }

    private fun cloneArgs() = mapOf(
        "audio_path" to "sample.wav", "prefix" to "host1", "target_model" to "qwen-audio-3.1-tts-plus",
    )

    private fun Request.jsonBody() = Json.parseToJsonElement(Buffer().apply { body!!.writeTo(this) }.readUtf8()).jsonObject
}
