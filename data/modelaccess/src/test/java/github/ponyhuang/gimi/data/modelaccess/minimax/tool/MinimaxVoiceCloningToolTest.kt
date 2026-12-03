package github.ponyhuang.gimi.data.modelaccess.minimax.tool

import com.google.adk.kt.tools.ToolContext
import github.ponyhuang.gimi.data.modelaccess.minimax.speech.MinimaxPendingVoiceStore
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolIds
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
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

class MinimaxVoiceCloningToolTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var workspaceDir: File
    private lateinit var pendingStore: MinimaxPendingVoiceStore
    private val toolContext = mockk<ToolContext>(relaxed = true)

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        workspaceDir = tempFolder.newFolder("workspace")
        pendingStore = MinimaxPendingVoiceStore(
            directory = tempFolder.newFolder("pending"),
            clockEpochSeconds = { 1_700_000_200L },
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun newApi(): MinimaxVoiceCloningApi = MinimaxVoiceCloningApi(
        apiKey = "test_key_123",
        httpClient = OkHttpClient.Builder().build(),
        v1BaseUrl = server.url("/v1").toString().trimEnd('/'),
        workspaceRoot = workspaceDir,
        pendingVoiceStore = pendingStore,
    )

    @Test
    fun cloneVoiceUploadsAudioAndPromptThenClonesAndRecordsPendingVoice() = runTest {
        val mainFile = File(workspaceDir, "样本音频.mp3").apply { writeBytes(ByteArray(1024) { 1 }) }
        val promptFile = File(workspaceDir, "prompt.wav").apply { writeBytes(ByteArray(512) { 2 }) }

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"file":{"file_id":111222333},"base_resp":{"status_code":0,"status_msg":"success"}}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"file":{"file_id":444555666},"base_resp":{"status_code":0,"status_msg":"success"}}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"demo_audio":"https://cdn.example.com/demo.mp3","base_resp":{"status_code":0,"status_msg":"success"}}""",
            ),
        )

        val tool = MinimaxVoiceCloningTool.cloneVoice(newApi())
        @Suppress("UNCHECKED_CAST")
        val result = tool.execute(
            toolContext,
            mapOf(
                "audio_path" to mainFile.absolutePath,
                "voice_id" to "voice_host_01",
                "preview_text" to "你好，世界",
                "preview_model" to "speech-2.8-hd",
                "prompt_audio_path" to promptFile.absolutePath,
                "prompt_text" to "这是一段示例文本。",
                "need_noise_reduction" to true,
                "need_volume_normalization" to true,
                "language_boost" to "Chinese",
            ),
        ) as Map<String, Any?>

        assertEquals("voice_host_01", result["voice_id"])
        assertEquals("pending_activation", result["status"])
        assertEquals("https://cdn.example.com/demo.mp3", result["demo_audio_url"])

        val uploadMainReq = server.takeRequest()
        assertEquals("POST", uploadMainReq.method)
        assertEquals("/v1/files/upload", uploadMainReq.path)
        assertEquals("Bearer test_key_123", uploadMainReq.getHeader("Authorization"))
        val uploadMainBody = uploadMainReq.body.readUtf8()
        assertTrue(uploadMainBody.contains("name=\"purpose\""))
        assertTrue(uploadMainBody.contains("voice_clone"))

        val uploadPromptReq = server.takeRequest()
        assertEquals("/v1/files/upload", uploadPromptReq.path)
        assertTrue(uploadPromptReq.body.readUtf8().contains("prompt_audio"))

        val cloneReq = server.takeRequest()
        assertEquals("POST", cloneReq.method)
        assertEquals("/v1/voice_clone", cloneReq.path)
        val cloneJson = Json.parseToJsonElement(cloneReq.body.readUtf8()).jsonObject
        assertEquals(111222333L, cloneJson["file_id"]?.jsonPrimitive?.longOrNull)
        assertEquals("voice_host_01", cloneJson["voice_id"]?.jsonPrimitive?.content)
        assertEquals(444555666L, cloneJson["clone_prompt"]?.jsonObject?.get("prompt_audio")?.jsonPrimitive?.longOrNull)
        assertEquals("这是一段示例文本。", cloneJson["clone_prompt"]?.jsonObject?.get("prompt_text")?.jsonPrimitive?.content)
        assertEquals("你好，世界", cloneJson["text"]?.jsonPrimitive?.content)
        assertEquals("speech-2.8-hd", cloneJson["model"]?.jsonPrimitive?.content)
        assertEquals(true, cloneJson["need_noise_reduction"]?.jsonPrimitive?.booleanOrNull)
        assertEquals(true, cloneJson["need_volume_normalization"]?.jsonPrimitive?.booleanOrNull)
        assertEquals("Chinese", cloneJson["language_boost"]?.jsonPrimitive?.content)

        val pending = pendingStore.listPending(server.url("/v1").toString(), "test_key_123")
        assertEquals(listOf("voice_host_01"), pending.map { it.voiceId })
    }

    @Test
    fun cloneVoiceRejectsPathsOutsideWorkspaceAndInvalidArguments() = runTest {
        val outsideFile = tempFolder.newFile("outside.mp3").apply { writeBytes(ByteArray(64)) }
        val insideFile = File(workspaceDir, "valid.m4a").apply { writeBytes(ByteArray(64)) }
        val tool = MinimaxVoiceCloningTool.cloneVoice(newApi())

        @Suppress("UNCHECKED_CAST")
        val traversalErr = tool.execute(
            toolContext,
            mapOf("audio_path" to outsideFile.absolutePath, "voice_id" to "voice_host_01"),
        ) as Map<String, Any?>
        assertTrue((traversalErr["error"] as String).contains("共享工作区"))

        @Suppress("UNCHECKED_CAST")
        val badIdErr = tool.execute(
            toolContext,
            mapOf("audio_path" to insideFile.absolutePath, "voice_id" to "123_bad_"),
        ) as Map<String, Any?>
        assertTrue((badIdErr["error"] as String).contains("voice_id"))

        @Suppress("UNCHECKED_CAST")
        val pairErr = tool.execute(
            toolContext,
            mapOf(
                "audio_path" to insideFile.absolutePath,
                "voice_id" to "voice_host_01",
                "prompt_audio_path" to insideFile.absolutePath,
            ),
        ) as Map<String, Any?>
        assertTrue((pairErr["error"] as String).contains("prompt_text"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun cloneVoiceSurfacesApiStatusCodeErrorWithoutSavingPendingVoice() = runTest {
        val insideFile = File(workspaceDir, "sample.wav").apply { writeBytes(ByteArray(128)) }
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"file":{"file_id":999},"base_resp":{"status_code":0,"status_msg":"success"}}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"base_resp":{"status_code":2038,"status_msg":"real-name verification required"}}""",
            ),
        )

        val tool = MinimaxVoiceCloningTool.cloneVoice(newApi())
        @Suppress("UNCHECKED_CAST")
        val res = tool.execute(
            toolContext,
            mapOf("audio_path" to insideFile.absolutePath, "voice_id" to "voice_host_02"),
        ) as Map<String, Any?>
        val err = res["error"] as String
        assertTrue(err.contains("2038"))
        assertTrue(pendingStore.listPending(server.url("/v1").toString(), "test_key_123").isEmpty())
    }

    @Test
    fun listVoicesReconcilesPendingAndActivatedVoices() = runTest {
        val v1Base = server.url("/v1").toString().trimEnd('/')
        pendingStore.record(v1Base, "test_key_123", "voice_activated", 1_700_000_000L)
        pendingStore.record(v1Base, "test_key_123", "voice_pending", 1_700_000_100L)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "base_resp":{"status_code":0,"status_msg":"success"},
                  "voice_cloning":[{"voice_id":"voice_activated","description":["Host"],"created_time":"2026-12-01"}]
                }
                """.trimIndent(),
            ),
        )

        val tool = MinimaxVoiceCloningTool.listVoices(newApi())
        assertEquals(OfficialToolIds.MINIMAX_LIST_VOICES, tool.name)
        @Suppress("UNCHECKED_CAST")
        val res = tool.execute(toolContext, emptyMap()) as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val voices = res["voices"] as List<Map<String, Any?>>
        assertEquals(2, voices.size)
        assertEquals("voice_activated", voices[0]["voice_id"])
        assertEquals("active", voices[0]["status"])
        assertEquals("voice_pending", voices[1]["voice_id"])
        assertEquals("pending_activation", voices[1]["status"])
        assertFalse(pendingStore.listPending(v1Base, "test_key_123").any { it.voiceId == "voice_activated" })
    }
}
