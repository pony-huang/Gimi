package github.ponyhuang.gimi.data.modelaccess.qwen.speech

import com.google.gson.JsonObject
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.AoqSessionSpec
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.FakeQwenAoqTransport
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqTicketClient
import github.ponyhuang.gimi.domain.voice.model.SpeechContextMessage
import github.ponyhuang.gimi.domain.voice.model.SpeechContextRole
import github.ponyhuang.gimi.domain.voice.repository.RecognitionEvent
import github.ponyhuang.gimi.domain.voice.repository.RecognitionRequest
import github.ponyhuang.gimi.domain.voice.repository.VoiceHandshakeException
import java.io.IOException
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 千问 AI 平台语音识别（AOQ Data 轨分块上行协议）单元测试。
 */
class DashScopeRecognizerTest {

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
    fun recognizeReturnsRecognizedTextAndSendsExpectedAoqRunTaskAndDataChunks() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val receivedAudioBytes = ArrayList<Byte>()
        val transport = FakeQwenAoqTransport { session, payload ->
            when {
                payload.actionOrNull() == "run-task" -> {
                    session.emitServerJson(DashScopeTestEvents.taskStarted())
                    // 心跳事件（heartbeat=true）应被忽略
                    session.emitServerJson(
                        """{"header":{"task_id":"t-1","event":"result-generated"},"payload":{"output":{"sentence":{"heartbeat":true,"text":"心跳噪音"}}}}""",
                    )
                    session.emitServerJson(DashScopeTestEvents.resultGenerated("今天天气不错"))
                }
                payload.get("type")?.asString == "input_audio_buffer.append" -> {
                    val decoded = Base64.getDecoder().decode(payload.get("audio").asString)
                    decoded.forEach { receivedAudioBytes += it }
                }
                payload.actionOrNull() == "finish-task" -> {
                    if (payload.getAsJsonObject("payload")?.get("input")?.isJsonObject == true) {
                        session.emitServerJson(DashScopeTestEvents.taskFinished())
                    } else {
                        session.emitServerJson(DashScopeTestEvents.taskFailed("InvalidParameter", "Missing payload.input"))
                    }
                }
            }
        }

        val text = recognizer(transport).recognize(request(byteArrayOf(1, 2, 3, 4)))

        assertEquals("今天天气不错", text)
        assertEquals(listOf(AoqSessionSpec.Recognition), transport.openedSpecs)
        assertEquals(listOf<Byte>(1, 2, 3, 4), receivedAudioBytes)
        assertTrue(transport.latestSession.closed.get())

        val recorded = server.takeRequest()
        assertEquals("moq", recorded.getHeader("x-dashscope-rtc-transport"))
        assertEquals("/api/v1/webrtc/inference?model=qwen-audio-3.1-asr-flash-message", recorded.path)

        val runTask = transport.latestSession.sentData.first()
        val header = runTask.getAsJsonObject("header")
        assertEquals("run-task", header.get("action").asString)
        assertEquals("duplex", header.get("streaming").asString)
        val payload = runTask.getAsJsonObject("payload")
        assertEquals("audio", payload.get("task_group").asString)
        assertEquals("asr", payload.get("task").asString)
        assertEquals("recognition", payload.get("function").asString)
        assertEquals("qwen-audio-3.1-asr-flash-message", payload.get("model").asString)
        val parameters = payload.getAsJsonObject("parameters")
        assertEquals("pcm", parameters.get("format").asString)
        assertEquals(16_000, parameters.get("sample_rate").asInt)
        assertEquals("near_meeting_16k", parameters.get("vad_model").asString)
        assertEquals(false, parameters.get("intermediate_result_enabled").asBoolean)
    }

    @Test
    fun streamingModelOmitsMessageOnlyParameters() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport { session, payload ->
            when (payload.actionOrNull()) {
                "run-task" -> {
                    session.emitServerJson(DashScopeTestEvents.taskStarted())
                    session.emitServerJson(DashScopeTestEvents.resultGenerated("今天天气不错"))
                }
                "finish-task" -> session.emitServerJson(DashScopeTestEvents.taskFinished())
            }
        }

        val text = recognizer(transport).recognize(
            request(byteArrayOf(1), modelId = "qwen-audio-3.1-asr-flash-streaming"),
        )

        assertEquals("今天天气不错", text)
        val parameters = transport.latestSession.sentData.first()
            .getAsJsonObject("payload")
            .getAsJsonObject("parameters")
        assertTrue(parameters.get("intermediate_result_enabled") == null)
        assertTrue(parameters.get("disfluency_removal_enabled") == null)
        assertEquals("near_meeting_16k", parameters.get("vad_model").asString)
    }

    @Test
    fun recognizeSendsConversationContextWhenPresent() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport { session, payload ->
            when (payload.actionOrNull()) {
                "run-task" -> {
                    session.emitServerJson(DashScopeTestEvents.taskStarted())
                    session.emitServerJson(DashScopeTestEvents.resultGenerated("Gimi"))
                }
                "finish-task" -> session.emitServerJson(DashScopeTestEvents.taskFinished())
            }
        }

        recognizer(transport).recognize(
            request(
                byteArrayOf(1),
                context = listOf(
                    SpeechContextMessage(SpeechContextRole.User, "Gimi"),
                    SpeechContextMessage(SpeechContextRole.Assistant, "你好"),
                ),
            ),
        )

        val context = transport.latestSession.sentData.first()
            .getAsJsonObject("payload")
            .getAsJsonObject("input")
            .getAsJsonArray("context")
        assertEquals(2, context.size())
        assertEquals("user", context[0].asJsonObject.get("role").asString)
        assertEquals(
            "input_text",
            context[0].asJsonObject.getAsJsonArray("content")[0].asJsonObject.get("type").asString,
        )
        assertEquals("assistant", context[1].asJsonObject.get("role").asString)
    }

    @Test
    fun recognizeDoesNotReplayAudioWhenTaskFails() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val audioMessages = AtomicInteger()
        val transport = FakeQwenAoqTransport { session, payload ->
            when {
                payload.actionOrNull() == "run-task" -> session.emitServerJson(DashScopeTestEvents.taskStarted())
                payload.get("type")?.asString == "input_audio_buffer.append" -> {
                    if (audioMessages.incrementAndGet() == 1) {
                        session.emitServerJson(DashScopeTestEvents.taskFailed("InvalidParameter", "参数错误"))
                    }
                }
            }
        }

        val error = runCatching {
            recognizer(transport).recognize(request(ByteArray(64)))
        }.exceptionOrNull()

        assertTrue(error is DashScopeTaskException)
        assertEquals("InvalidParameter", (error as DashScopeTaskException).errorCode)
        assertEquals(1, audioMessages.get())
        assertEquals(1, server.requestCount)
        assertTrue(transport.latestSession.closed.get())
    }

    @Test
    fun recognizeSurfacesHandshakeAuthenticationFailure() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        val transport = FakeQwenAoqTransport()

        val error = runCatching {
            recognizer(transport).recognize(request(byteArrayOf(1)))
        }.exceptionOrNull()

        assertTrue(error is VoiceHandshakeException)
        assertEquals(401, (error as VoiceHandshakeException).statusCode)
        assertTrue(transport.sessions.isEmpty())
    }

    @Test
    fun recognizeReportsEmptyResultAsFailure() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport { session, payload ->
            when (payload.actionOrNull()) {
                "run-task" -> session.emitServerJson(DashScopeTestEvents.taskStarted())
                "finish-task" -> session.emitServerJson(DashScopeTestEvents.taskFinished())
            }
        }

        val error = runCatching {
            recognizer(transport).recognize(request(byteArrayOf(1)))
        }.exceptionOrNull()

        assertTrue(error is IOException)
    }

    @Test
    fun streamingRecognizerEmitsPartialThenFinalResults() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport { session, payload ->
            when (payload.actionOrNull()) {
                "run-task" -> {
                    session.emitServerJson(DashScopeTestEvents.taskStarted())
                    session.emitServerJson(DashScopeTestEvents.resultGenerated("今天", sentenceId = 1, sentenceEnd = false))
                    session.emitServerJson(DashScopeTestEvents.resultGenerated("今天天气不错", sentenceId = 1, sentenceEnd = true))
                }
                "finish-task" -> session.emitServerJson(DashScopeTestEvents.taskFinished())
            }
        }

        val events = streamingRecognizer(transport).recognize(request(byteArrayOf(1, 2))).toList()

        assertEquals(2, events.size)
        assertEquals(RecognitionEvent.Partial("今天"), events[0])
        assertEquals(RecognitionEvent.Final("今天天气不错"), events[1])
    }

    private fun protocol(transport: FakeQwenAoqTransport) =
        DashScopeRecognitionProtocol(QwenAoqTicketClient(OkHttpClient()), transport)

    private fun recognizer(transport: FakeQwenAoqTransport) =
        DashScopeOneShotRecognizer(protocol(transport))

    private fun streamingRecognizer(transport: FakeQwenAoqTransport) =
        DashScopeStreamingRecognizer(protocol(transport))

    private fun request(
        pcm: ByteArray,
        context: List<SpeechContextMessage> = emptyList(),
        modelId: String = "qwen-audio-3.1-asr-flash-message",
    ) = RecognitionRequest(
        pcm16 = pcm,
        modelId = modelId,
        apiKey = "test-key",
        baseUrl = server.url("/api/v1/webrtc/inference").toString(),
        context = context,
    )

    private fun JsonObject.actionOrNull(): String? =
        getAsJsonObject("header")?.get("action")?.asString
}
