@file:OptIn(com.google.adk.kt.annotations.ExperimentalLiveApi::class)

package github.ponyhuang.gimi.data.modelaccess.qwen.realtime

import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.RealtimeInput
import com.google.adk.kt.types.Blob
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.GenerateContentConfig
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import com.google.adk.kt.types.Schema
import com.google.adk.kt.types.Tool
import com.google.gson.JsonObject
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.AoqSessionSpec
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.FakeQwenAoqSession
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.FakeQwenAoqTransport
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqTicketClient
import github.ponyhuang.gimi.data.modelaccess.shared.RealtimeManualInputSink
import github.ponyhuang.gimi.domain.voice.repository.RealtimeFunctionCallSink
import github.ponyhuang.gimi.domain.voice.repository.RealtimeTurnControlSink
import github.ponyhuang.gimi.domain.voice.repository.VoiceAudioMarkers
import github.ponyhuang.gimi.domain.voice.repository.VoiceHandshakeException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * 千问 AI 平台 Realtime（`Qwen-Omni-Realtime` 与 `Qwen-Audio-Realtime`）AOQ 模型单元测试：
 * 覆盖一次性 `moq` 建连凭证分配、`session.update`（`smart_turn_v2` / `semantic_vad`）时序、
 * `session.updated` 前外部音频与历史缓冲、AOQ Audio 轨下行音频与 `text + stash` 实时字幕、
 * 双端打断清空播放缓冲，以及 `Qwen-Omni-Realtime` 通话内图文手动输入。
 */
class QwenRealtimeModelTest {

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

    private fun model(
        transport: FakeQwenAoqTransport,
        modelId: String = "qwen-audio-3.1-realtime-plus",
        voice: String = "longanqian_v3.1",
        workspaceId: String? = null,
    ): QwenRealtimeModel = QwenRealtimeModel(
        endpoint = server.url("/api/v1/webrtc/realtime").toString(),
        model = modelId,
        apiKey = "sk-test",
        voice = voice,
        workspaceId = workspaceId,
        ticketClient = QwenAoqTicketClient(OkHttpClient()),
        aoqTransport = transport,
    )

    private fun connectRequest(
        tools: List<FunctionDeclaration> = emptyList(),
    ) = LlmRequest(
        model = null,
        config = GenerateContentConfig(
            systemInstruction = Content.fromText(Role.SYSTEM, "test persona"),
            tools = tools.takeUnless { it.isEmpty() }?.let { listOf(Tool(functionDeclarations = it)) },
        ),
    )

    @Test
    fun `first control frame is session update and buffered 16k audio flushes to external stream after ack`() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport { session, payload ->
            if (payload.get("type")?.asString == "session.update") {
                session.emitServerJson("""{"type":"session.updated"}""")
            }
        }

        val connection = model(transport).connect(connectRequest())
        assertEquals(listOf(AoqSessionSpec.Realtime), transport.openedSpecs)
        val aoqSession = transport.latestSession

        // 配置确认前的上行音频进入缓冲，确认后开启 Audio 媒体轨并推入外部音频流（不再走 JSON append）。
        val pcm = ByteArray(16) { it.toByte() }
        connection.sendRealtime(RealtimeInput.Audio(Blob(mimeType = "audio/pcm;rate=16000", data = pcm)))

        val pump = launch(Dispatchers.IO) { runCatching { connection.receive().collect {} } }
        withContext(Dispatchers.IO) {
            withTimeoutOrNull(5_000) {
                while (aoqSession.pushedPcmFrames.isEmpty()) delay(10)
            }
        }
        assertEquals(listOf(true), aoqSession.audioSendStates)
        assertEquals(1, aoqSession.pushedPcmFrames.size)
        assertTrue(pcm.contentEquals(aoqSession.pushedPcmFrames.first()))

        val sessionUpdate = aoqSession.sentData.first()
        assertEquals("session.update", sessionUpdate.get("type").asString)
        val session = sessionUpdate.getAsJsonObject("session")
        assertEquals("test persona", session.get("instructions").asString)
        assertEquals("longanqian_v3.1", session.get("voice").asString)
        assertEquals("smart_turn_v2", session.getAsJsonObject("turn_detection").get("type").asString)

        val ticketReq = server.takeRequest()
        assertEquals("moq", ticketReq.getHeader("x-dashscope-rtc-transport"))
        assertEquals("/api/v1/webrtc/realtime?model=qwen-audio-3.1-realtime-plus", ticketReq.path)

        pump.cancel()
        connection.closeSession()
        assertTrue(aoqSession.closed.get())
    }

    @Test
    fun `downstream audio track and data events map to transcripts markers audio parts and turn completion`() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport { session, payload ->
            if (payload.get("type")?.asString == "session.update") {
                session.emitServerJson("""{"type":"session.updated"}""")
                session.emitServerJson(
                    """{"type":"conversation.item.input_audio_transcription.delta","text":"你","stash":"好"}""",
                )
                session.emitServerJson(
                    """{"type":"conversation.item.input_audio_transcription.completed","transcript":"你好"}""",
                )
                session.emitServerJson("""{"type":"input_audio_buffer.committed","item_id":"u1"}""")
                session.emitServerJson("""{"type":"response.created"}""")
                session.emitDownlinkAudio(byteArrayOf(1, 2, 3, 4))
                session.emitServerJson("""{"type":"response.audio_transcript.delta","delta":"今天天气"}""")
                session.emitServerJson("""{"type":"response.audio_transcript.done","transcript":"今天天气很好"}""")
                session.emitServerJson("""{"type":"response.done","response":{"status":"completed"}}""")
            }
        }

        val connection = model(transport).connect(connectRequest())
        val responses = withContext(Dispatchers.IO) {
            withTimeoutOrNull(5_000) { connection.receive().take(6).toList() }
        }
        assertEquals(6, responses?.size)

        // 用户实时字幕拼接 text + stash（"你" + "好" = "你好"）
        assertEquals("你好", responses!![0].inputTranscription?.text)
        assertEquals(false, responses[0].inputTranscription?.finished)
        assertEquals("你好", responses[1].inputTranscription?.text)
        assertEquals(true, responses[1].inputTranscription?.finished)

        assertTrue(responses[2].customMetadata?.get(VoiceAudioMarkers.TURN_COMMITTED) == true)

        val audioPart = responses[3].content?.parts?.singleOrNull()?.inlineData
        assertNotNull(audioPart)
        assertEquals("audio/pcm;rate=24000", audioPart?.mimeType)
        assertTrue(byteArrayOf(1, 2, 3, 4).contentEquals(audioPart?.data))

        assertEquals("今天天气", responses[4].outputTranscription?.text)
        assertTrue(responses[5].turnComplete == true)
        connection.closeSession()
    }

    @Test
    fun `server speech_started interrupts sdk playout and drops residual audio until next response`() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport { session, payload ->
            if (payload.get("type")?.asString == "session.update") {
                session.emitServerJson("""{"type":"session.updated"}""")
                session.emitServerJson("""{"type":"response.created"}""")
                session.emitDownlinkAudio(byteArrayOf(1, 2))
                session.emitServerJson("""{"type":"input_audio_buffer.speech_started"}""")
                session.emitDownlinkAudio(byteArrayOf(9, 9))
                session.emitServerJson("""{"type":"response.created"}""")
                session.emitDownlinkAudio(byteArrayOf(3, 4))
            }
        }

        val connection = model(transport).connect(connectRequest())
        val responses = withContext(Dispatchers.IO) {
            withTimeoutOrNull(5_000) { connection.receive().take(3).toList() }
        }
        assertEquals(3, responses?.size)
        assertTrue(byteArrayOf(1, 2).contentEquals(responses!![0].content?.parts?.single()?.inlineData?.data))
        assertTrue(responses[1].interrupted == true)
        assertTrue(byteArrayOf(3, 4).contentEquals(responses[2].content?.parts?.single()?.inlineData?.data))
        assertTrue(transport.latestSession.interruptPlayoutCount.get() >= 1)
        connection.closeSession()
    }

    @Test
    fun `omni realtime supports manual text and jpeg image submission over data track`() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport { session, payload ->
            if (payload.get("type")?.asString == "session.update") {
                session.emitServerJson("""{"type":"session.updated"}""")
            }
        }

        val connection = model(
            transport = transport,
            modelId = "qwen3.8-omni-flash-realtime",
            voice = "Tina",
        ).connect(connectRequest())
        val aoqSession = transport.latestSession
        val pump = launch(Dispatchers.IO) { runCatching { connection.receive().collect {} } }

        try {
            val sink = connection as RealtimeManualInputSink
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(5_000) { while (!sink.manualInputReady) delay(10) }
            }
            assertTrue(sink.manualInputReady)

            // 构造最小合法 JPEG 头字节串（<= 190 KB），纯 JVM 下无需 Bitmap 解码即可直通
            val tinyJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)
            sink.submitUserContent(
                Content(
                    role = Role.USER,
                    parts = listOf(
                        Part(text = "看看这张图里有什么？"),
                        Part(inlineData = Blob(mimeType = "image/jpeg", data = tinyJpeg)),
                    ),
                ),
            )

            val types = aoqSession.sentData.map { it.get("type").asString }
            // 顺序：session.update -> (静音保底 append) -> input_image_buffer.append -> input_audio_buffer.commit -> conversation.item.create -> response.create
            assertTrue("input_image_buffer.append" in types)
            assertTrue("input_audio_buffer.commit" in types)
            assertTrue("conversation.item.create" in types)
            assertEquals("response.create", types.last())
            assertTrue(types.indexOf("input_image_buffer.append") < types.indexOf("input_audio_buffer.commit"))
            assertTrue(types.indexOf("input_audio_buffer.commit") < types.indexOf("response.create"))

            val omniSessionUpdate = aoqSession.sentData.first().getAsJsonObject("session")
            assertEquals("semantic_vad", omniSessionUpdate.getAsJsonObject("turn_detection").get("type").asString)
            assertEquals("Tina", omniSessionUpdate.getAsJsonObject("audio").getAsJsonObject("output").get("voice").asString)
        } finally {
            connection.closeSession()
            pump.cancel()
        }
    }

    @Test
    fun `audio realtime rejects manual image attachment while allowing manual text`() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport { session, payload ->
            if (payload.get("type")?.asString == "session.update") {
                session.emitServerJson("""{"type":"session.updated"}""")
            }
        }
        val connection = model(transport, modelId = "qwen-audio-3.1-realtime-plus").connect(connectRequest())
        val pump = launch(Dispatchers.IO) { runCatching { connection.receive().collect {} } }
        try {
            val sink = connection as RealtimeManualInputSink
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(5_000) { while (!sink.manualInputReady) delay(10) }
            }
            val tinyJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1)
            val imgError = runCatching {
                sink.submitUserContent(
                    Content(
                        role = Role.USER,
                        parts = listOf(Part(inlineData = Blob(mimeType = "image/jpeg", data = tinyJpeg))),
                    ),
                )
            }.exceptionOrNull()
            assertTrue(imgError is UnsupportedOperationException)

            // 纯文本在 Audio Realtime 模型上正常通过
            sink.submitUserContent(Content.fromText(Role.USER, "补充一句文字说明"))
            val types = transport.latestSession.sentData.map { it.get("type").asString }
            assertTrue("conversation.item.create" in types)
            assertEquals("response.create", types.last())
        } finally {
            connection.closeSession()
            pump.cancel()
        }
    }

    @Test
    fun `close unblocks waiting receiver and concurrent receivers are rejected`() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport()
        val connection = model(transport).connect(connectRequest())
        val waiting = async(start = CoroutineStart.UNDISPATCHED) {
            runCatching { connection.receive().toList() }
        }
        try {
            connection.receive().toList()
            fail("Expected single receiver enforcement")
        } catch (_: IllegalStateException) {
            // 并发接收必须失败
        } finally {
            connection.closeSession()
        }
        val settled = withContext(Dispatchers.IO) {
            withTimeoutOrNull(5_000) { waiting.await() }
        }
        assertNotNull("closeSession 应解锁等待中的接收方", settled)
    }

    @Test
    fun `local barge in cancels only an active response and interrupts playout`() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val controls = java.util.concurrent.CopyOnWriteArrayList<String>()
        val transport = FakeQwenAoqTransport { session, payload ->
            val type = payload.get("type").asString
            controls += type
            if (type == "session.update") {
                session.emitServerJson("""{"type":"session.updated"}""")
                session.emitServerJson("""{"type":"response.created"}""")
                session.emitServerJson(
                    """{"type":"response.output_item.added","item":{"type":"function_call","call_id":"c1","name":"get_weather"}}""",
                )
                session.emitServerJson(
                    """{"type":"response.function_call_arguments.delta","call_id":"c1","delta":"{\"city\":"}""",
                )
                session.emitDownlinkAudio(byteArrayOf(1, 2, 3))
            }
            if (type == "response.cancel") {
                session.emitServerJson(
                    """{"type":"response.function_call_arguments.done","call_id":"c1","name":"get_weather","arguments":"{\"city\":\"杭州\"}"}""",
                )
                session.emitDownlinkAudio(byteArrayOf(4, 5, 6))
                session.emitServerJson("""{"type":"response.done","response":{"status":"cancelled"}}""")
            }
        }

        val connection = model(transport).connect(connectRequest(tools = listOf(weatherDeclaration())))
        val received = java.util.concurrent.atomic.AtomicBoolean(false)
        val receivedAudioCount = java.util.concurrent.atomic.AtomicInteger()
        val lateToolCalls = java.util.concurrent.atomic.AtomicInteger()
        val completed = java.util.concurrent.atomic.AtomicBoolean(false)
        val pump = launch(Dispatchers.IO) {
            runCatching {
                connection.receive().collect {
                    if (it.content != null) {
                        received.set(true)
                        receivedAudioCount.incrementAndGet()
                        if (it.content?.parts.orEmpty().any { part -> part.functionCall != null }) {
                            lateToolCalls.incrementAndGet()
                        }
                    }
                    if (it.turnComplete == true) completed.set(true)
                }
            }
        }
        try {
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(5_000) { while (!received.get()) delay(10) }
            }
            assertTrue(received.get())
            val beforeCancel = receivedAudioCount.get()
            val sink = connection as RealtimeTurnControlSink
            sink.cancelResponse()
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(5_000) { while (!completed.get()) delay(10) }
            }
            assertTrue(completed.get())
            assertEquals("取消后的残余音频不得上抛", beforeCancel, receivedAudioCount.get())
            assertEquals("取消后才定稿的工具调用不得执行", 0, lateToolCalls.get())
            sink.cancelResponse()
            assertEquals(1, controls.count { it == "response.cancel" })
            assertTrue(transport.latestSession.interruptPlayoutCount.get() >= 1)
        } finally {
            connection.closeSession()
            pump.cancel()
        }
    }

    @Test
    fun `ticket handshake 401 failure is thrown immediately on connect`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(401)
                .setBody("""{"code":"provider_auth_failed","message":"Authentication failed."}"""),
        )
        val transport = FakeQwenAoqTransport()
        val error = runCatching {
            model(transport).connect(connectRequest())
        }.exceptionOrNull()

        assertNotNull(error)
        assertTrue(error is VoiceHandshakeException)
        assertEquals(401, (error as VoiceHandshakeException).statusCode)
        assertEquals("provider_auth_failed", error.requestError?.code)
        assertTrue(transport.sessions.isEmpty())
    }

    @Test
    fun `function call finalizes into a response and writes back with a second round trigger`() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val transport = FakeQwenAoqTransport { session, payload ->
            if (payload.get("type")?.asString == "session.update") {
                session.emitServerJson("""{"type":"session.updated"}""")
                session.emitServerJson(
                    """{"type":"response.output_item.added","item":{"type":"function_call","call_id":"c1","name":"get_weather"}}""",
                )
                session.emitServerJson(
                    """{"type":"response.function_call_arguments.delta","call_id":"c1","delta":"{\"city\":"}""",
                )
                session.emitServerJson(
                    """{"type":"response.function_call_arguments.done","call_id":"c1","name":"get_weather","arguments":"{\"city\":\"杭州\"}"}""",
                )
                session.emitServerJson("""{"type":"response.done","response":{"status":"completed"}}""")
            }
        }

        val connection = model(transport).connect(connectRequest(tools = listOf(weatherDeclaration())))
        val responses = withContext(Dispatchers.IO) {
            withTimeoutOrNull(5_000) { connection.receive().take(2).toList() }
        }
        assertEquals(2, responses?.size)
        val functionCall = responses!![0].content?.parts?.singleOrNull()?.functionCall
        assertNotNull(functionCall)
        assertEquals("get_weather", functionCall?.name)
        assertEquals("c1", functionCall?.id)
        assertEquals("杭州", functionCall?.args?.get("city"))
        assertTrue(responses[1].turnComplete == true)

        val sink = connection as RealtimeFunctionCallSink
        sink.sendFunctionResult("c1", """{"temperature":18}""")
        sink.sendResponseTrigger()

        val sent = transport.latestSession.sentData
        val output: JsonObject = sent.last { it.toString().contains("function_call_output") }
        assertEquals("conversation.item.create", output.get("type").asString)
        val item = output.getAsJsonObject("item")
        assertEquals("function_call_output", item.get("type").asString)
        assertEquals("c1", item.get("call_id").asString)
        assertEquals("""{"temperature":18}""", item.get("output").asString)
        assertEquals("response.create", sent.last().get("type").asString)
        connection.closeSession()
    }

    @Test
    fun `sendHistory buffers and flushes conversation items before enabling external audio`() = runTest {
        server.enqueue(FakeQwenAoqTransport.mockTicketResponse())
        val timeline = java.util.concurrent.CopyOnWriteArrayList<String>()
        lateinit var trackedSession: FakeQwenAoqSession
        val transport = object : FakeQwenAoqTransport(autoConnect = true) {
            override suspend fun openSession(
                ticket: github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqConnectTicket,
                spec: AoqSessionSpec,
            ): github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqSession {
                val s = object : FakeQwenAoqSession({ self, payload ->
                    timeline += "data:${payload.get("type")?.asString}"
                    if (payload.get("type")?.asString == "session.update") {
                        self.emitServerJson("""{"type":"session.updated"}""")
                    }
                }) {
                    override suspend fun setAudioSendEnabled(enabled: Boolean) {
                        super.setAudioSendEnabled(enabled)
                        timeline += "audioEnabled:$enabled"
                    }

                    override suspend fun pushExternalPcm16(pcm16: ByteArray) {
                        super.pushExternalPcm16(pcm16)
                        timeline += "pcm:${pcm16.size}"
                    }
                }
                trackedSession = s
                s.emitConnected()
                return s
            }
        }

        val connection = model(transport).connect(connectRequest())
        connection.sendHistory(
            listOf(
                Content.fromText(Role.USER, "你好，之前聊到哪里了？"),
                Content.fromText(Role.MODEL, "上次聊到了千问实时语音。"),
            ),
        )
        val pcm = ByteArray(16) { it.toByte() }
        connection.sendRealtime(RealtimeInput.Audio(Blob(mimeType = "audio/pcm;rate=16000", data = pcm)))

        val pump = launch(Dispatchers.IO) { runCatching { connection.receive().collect {} } }
        try {
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(5_000) {
                    while (timeline.size < 5) delay(10)
                    true
                }
            }
            assertEquals(
                listOf(
                    "data:session.update",
                    "data:conversation.item.create",
                    "data:conversation.item.create",
                    "audioEnabled:true",
                    "pcm:16",
                ),
                timeline.toList(),
            )
            assertEquals(2, trackedSession.sentData.count { it.get("type").asString == "conversation.item.create" })
        } finally {
            connection.closeSession()
            pump.cancel()
        }
    }

    private companion object {
        fun weatherDeclaration() = FunctionDeclaration(
            name = "get_weather",
            description = "Query city weather",
            parameters = Schema(
                type = com.google.adk.kt.types.Type.OBJECT,
                properties = mapOf("city" to Schema(type = com.google.adk.kt.types.Type.STRING)),
                required = listOf("city"),
            ),
        )
    }
}
