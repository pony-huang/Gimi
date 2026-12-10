package github.ponyhuang.gimi.data.modelaccess.qwen.speech

import com.google.gson.JsonObject
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.AoqSessionSpec
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.FakeQwenAoqTransport
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqTicketClient
import github.ponyhuang.gimi.domain.voice.repository.SynthesisRequest
import java.io.IOException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 千问 AI 平台实时语音合成（AOQ PCM 24kHz Segment 接收侧回调协议）单元测试。
 */
class DashScopeSynthesizerTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun synthesizeStreamsReceivedAudioFramesAndReleasesSessionImmediatelyOnTaskFinished() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport { session, payload ->
            when (payload.actionOrNull()) {
                "run-task" -> session.emitServerJson(DashScopeTestEvents.taskStarted())
                "continue-task" -> {
                    session.emitServerJson(DashScopeTestEvents.sentenceSynthesis())
                    session.emitDownlinkAudio(byteArrayOf(1, 2, 3))
                    session.emitDownlinkAudio(byteArrayOf(4, 5))
                }
                "finish-task" -> {
                    if (payload.getAsJsonObject("payload")?.get("input")?.isJsonObject == true) {
                        session.emitServerJson(DashScopeTestEvents.taskFinished())
                    } else {
                        session.emitServerJson(DashScopeTestEvents.taskFailed("InvalidParameter", "Missing payload.input"))
                    }
                }
            }
        }

        val audio = synthesizer(transport).synthesize(request()).toList()

        assertEquals(listOf(AoqSessionSpec.Synthesis), transport.openedSpecs)
        assertEquals(2, audio.size)
        assertArrayEquals(byteArrayOf(1, 2, 3), audio[0])
        assertArrayEquals(byteArrayOf(4, 5), audio[1])
        assertTrue(transport.latestSession.closed.get())

        val recorded = server.takeRequest()
        assertEquals("moq", recorded.getHeader("x-dashscope-rtc-transport"))
        assertEquals("/api/v1/webrtc/inference?model=qwen-audio-3.1-tts-flash", recorded.path)

        val sent = transport.latestSession.sentData
        val runTask = sent[0]
        val payload = runTask.getAsJsonObject("payload")
        assertEquals("tts", payload.get("task").asString)
        assertEquals("SpeechSynthesizer", payload.get("function").asString)
        assertEquals("qwen-audio-3.1-tts-flash", payload.get("model").asString)
        val parameters = payload.getAsJsonObject("parameters")
        assertEquals("PlainText", parameters.get("text_type").asString)
        assertEquals("longanlingxin_v3.1", parameters.get("voice").asString)
        assertEquals("pcm", parameters.get("format").asString)
        assertEquals(24_000, parameters.get("sample_rate").asInt)

        val continueTask = sent[1]
        assertEquals(
            "床前明月光",
            continueTask.getAsJsonObject("payload").getAsJsonObject("input").get("text").asString,
        )
        assertEquals(
            runTask.getAsJsonObject("header").get("task_id").asString,
            continueTask.getAsJsonObject("header").get("task_id").asString,
        )
    }

    @Test
    fun plusRoutesOnlyFlashExclusiveVoicesToFlash() = runTest {
        val plus = QwenAudioTtsVoices.MODEL_ID_31_PLUS
        val flash = QwenAudioTtsVoices.MODEL_ID_31_FLASH
        val cases = listOf(
            "yuxiaoyun_v3.1" to flash,
            "longanlingxin_v3.1" to plus,
            "qwen-audio-3.1-tts-plus-cloned-voice" to plus,
        )
        for ((voiceId, expectedModel) in cases) {
            server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
            val transport = FakeQwenAoqTransport { session, payload ->
                when (payload.actionOrNull()) {
                    "run-task" -> session.emitServerJson(DashScopeTestEvents.taskStarted())
                    "continue-task" -> session.emitDownlinkAudio(byteArrayOf(1, 2))
                    "finish-task" -> session.emitServerJson(DashScopeTestEvents.taskFinished())
                }
            }

            synthesizer(transport).synthesize(request().copy(modelId = plus, voiceId = voiceId)).toList()

            assertEquals("/api/v1/webrtc/inference?model=$expectedModel", server.takeRequest().path)
            val payload = transport.latestSession.sentData.first().getAsJsonObject("payload")
            assertEquals(expectedModel, payload.get("model").asString)
            assertEquals(voiceId, payload.getAsJsonObject("parameters").get("voice").asString)
        }
    }

    @Test
    fun synthesizeFailsWhenTaskFails() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport { session, payload ->
            if (payload.actionOrNull() == "run-task") {
                session.emitServerJson(DashScopeTestEvents.taskStarted())
                session.emitServerJson(DashScopeTestEvents.taskFailed("InvalidParameter", "音色不存在"))
            }
        }

        val error = runCatching {
            synthesizer(transport).synthesize(request()).toList()
        }.exceptionOrNull()

        assertTrue(error is DashScopeTaskException)
        assertEquals("InvalidParameter", (error as DashScopeTaskException).errorCode)
        assertTrue(transport.latestSession.closed.get())
    }

    @Test
    fun synthesizeFailsWhenNoAudioArrives() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport { session, payload ->
            when (payload.actionOrNull()) {
                "run-task" -> session.emitServerJson(DashScopeTestEvents.taskStarted())
                "finish-task" -> session.emitServerJson(DashScopeTestEvents.taskFinished())
            }
        }

        val error = runCatching {
            synthesizer(transport).synthesize(request()).toList()
        }.exceptionOrNull()

        assertTrue(error is IOException)
        assertTrue(transport.latestSession.closed.get())
    }

    private fun synthesizer(transport: FakeQwenAoqTransport) =
        DashScopeSynthesizer(QwenAoqTicketClient(OkHttpClient()), transport)

    private fun request() = SynthesisRequest(
        text = "床前明月光",
        voiceId = "longanlingxin_v3.1",
        modelId = "qwen-audio-3.1-tts-flash",
        apiKey = "test-key",
        baseUrl = server.url("/api/v1/webrtc/inference").toString(),
    )

    private fun JsonObject.actionOrNull(): String? =
        getAsJsonObject("header")?.get("action")?.asString
}
