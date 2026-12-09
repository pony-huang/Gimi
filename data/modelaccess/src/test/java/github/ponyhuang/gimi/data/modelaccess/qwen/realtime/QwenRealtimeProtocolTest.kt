package github.ponyhuang.gimi.data.modelaccess.qwen.realtime

import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import com.google.adk.kt.types.Schema
import com.google.adk.kt.types.Type
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 千问 AI 平台 Realtime（`Qwen-Omni-Realtime` 与 `Qwen-Audio-Realtime`）AOQ Data 轨事件协议测试。
 */
class QwenRealtimeProtocolTest {

    @Test
    fun roleUpdateOnlyChangesInstructions() {
        val payload = QwenRealtimeProtocol.instructionsUpdate("新的角色正文")
        assertEquals("session.update", payload.get("type").asString)
        val session = payload.getAsJsonObject("session")
        assertEquals(setOf("instructions"), session.keySet())
        assertEquals("新的角色正文", session.get("instructions").asString)
    }

    @Test
    fun createMessageItemCreatesUserMessageWithInputTextAndOptionalIds() {
        val content = Content(
            role = Role.USER,
            parts = listOf(Part(text = "请帮我总结一下上次的对话")),
        )
        val payload = QwenRealtimeProtocol.createMessageItem(
            content = content,
            itemId = "item_123",
            previousItemId = "item_abc",
        )
        assertEquals("conversation.item.create", payload.get("type").asString)
        assertEquals("item_abc", payload.get("previous_item_id").asString)
        val item = payload.getAsJsonObject("item")
        assertEquals("item_123", item.get("id").asString)
        assertEquals("message", item.get("type").asString)
        assertEquals("user", item.get("role").asString)
        val parts = item.getAsJsonArray("content")
        assertEquals(1, parts.size())
        assertEquals("input_text", parts[0].asJsonObject.get("type").asString)
        assertEquals("请帮我总结一下上次的对话", parts[0].asJsonObject.get("text").asString)
    }

    @Test
    fun createMessageItemCreatesAssistantMessageWithOutputTextType() {
        val content = Content(
            role = Role.MODEL,
            parts = listOf(Part(text = "好的，上次我们聊到了实时语音。")),
        )
        val payload = QwenRealtimeProtocol.createMessageItem(content)
        assertEquals("conversation.item.create", payload.get("type").asString)
        assertNull(payload.get("previous_item_id"))
        val item = payload.getAsJsonObject("item")
        assertNull(item.get("id"))
        assertEquals("message", item.get("type").asString)
        assertEquals("assistant", item.get("role").asString)
        val parts = item.getAsJsonArray("content")
        assertEquals(1, parts.size())
        assertEquals("output_text", parts[0].asJsonObject.get("type").asString)
        assertEquals("好的，上次我们聊到了实时语音。", parts[0].asJsonObject.get("text").asString)
    }

    @Test
    fun createMessageItemCreatesSystemMessageWithInputTextType() {
        val content = Content(
            role = Role.SYSTEM,
            parts = listOf(Part(text = "你是一个中文助手。")),
        )
        val payload = QwenRealtimeProtocol.createMessageItem(content)
        val item = payload.getAsJsonObject("item")
        assertEquals("system", item.get("role").asString)
        val parts = item.getAsJsonArray("content")
        assertEquals("input_text", parts[0].asJsonObject.get("type").asString)
        assertEquals("你是一个中文助手。", parts[0].asJsonObject.get("text").asString)
    }

    @Test
    fun historyMessagesFiltersThoughtAndEmptyMessages() {
        val history = listOf(
            Content(
                role = Role.USER,
                parts = listOf(Part(text = "第一问")),
            ),
            Content(
                role = Role.MODEL,
                parts = listOf(Part(text = "内部思考", thought = true)),
            ),
            Content(
                role = Role.MODEL,
                parts = listOf(
                    Part(text = "思考中", thought = true),
                    Part(text = "第一答"),
                ),
            ),
        )
        val payloads = QwenRealtimeProtocol.historyMessages(history)
        assertEquals(2, payloads.size)

        val item0 = payloads[0].getAsJsonObject("item")
        assertEquals("user", item0.get("role").asString)
        assertEquals("第一问", item0.getAsJsonArray("content")[0].asJsonObject.get("text").asString)

        val item1 = payloads[1].getAsJsonObject("item")
        assertEquals("assistant", item1.get("role").asString)
        assertEquals("output_text", item1.getAsJsonArray("content")[0].asJsonObject.get("type").asString)
        assertEquals("第一答", item1.getAsJsonArray("content")[0].asJsonObject.get("text").asString)
    }

    @Test
    fun `sessionUpdate for audio realtime uses smart_turn_v2`() {
        val payload = QwenRealtimeProtocol.sessionUpdate(
            instructions = "voice persona",
            voice = "longanqian_v3.1",
            modelId = "qwen-audio-3.1-realtime-plus",
        )
        assertEquals("session.update", payload.get("type").asString)

        val session = payload.getAsJsonObject("session")
        assertEquals("voice persona", session.get("instructions").asString)
        assertEquals("longanqian_v3.1", session.get("voice").asString)
        val modalities = session.getAsJsonArray("modalities")
        assertEquals("audio", modalities.get(0).asString)
        assertEquals("text", modalities.get(1).asString)
        assertEquals("pcm", session.get("input_audio_format").asString)
        assertEquals("pcm", session.get("output_audio_format").asString)

        val turnDetection = session.getAsJsonObject("turn_detection")
        assertEquals("smart_turn_v2", turnDetection.get("type").asString)
        assertEquals(0.5, turnDetection.get("threshold").asDouble, 1e-6)
    }

    @Test
    fun `sessionUpdate for omni 3_8 realtime uses semantic_vad and nested audio config`() {
        val payload = QwenRealtimeProtocol.sessionUpdate(
            instructions = "omni persona",
            voice = "Tina",
            modelId = "qwen3.8-omni-flash-realtime",
        )
        assertEquals("session.update", payload.get("type").asString)

        val session = payload.getAsJsonObject("session")
        assertEquals("omni persona", session.get("instructions").asString)
        assertEquals("Tina", session.get("voice").asString)

        val audio = session.getAsJsonObject("audio")
        val inputFormat = audio.getAsJsonObject("input").getAsJsonObject("format")
        assertEquals("pcm", inputFormat.get("type").asString)
        assertEquals(16_000, inputFormat.get("sample_rate").asInt)
        val output = audio.getAsJsonObject("output")
        assertEquals("Tina", output.get("voice").asString)
        assertEquals(24_000, output.getAsJsonObject("format").get("sample_rate").asInt)

        assertEquals(
            "qwen3-asr-flash-realtime",
            session.getAsJsonObject("input_audio_transcription").get("model").asString,
        )
        val turnDetection = session.getAsJsonObject("turn_detection")
        assertEquals("semantic_vad", turnDetection.get("type").asString)
        assertEquals(800, turnDetection.get("silence_duration_ms").asInt)
    }

    @Test
    fun `local VAD turn control commits audio before requesting a response`() {
        val controls = QwenRealtimeProtocol.commitAudioTurn()

        assertEquals(
            listOf("input_audio_buffer.commit", "response.create"),
            controls.map { it.get("type").asString },
        )
    }

    @Test
    fun `local barge in can cancel the active response`() {
        assertEquals("response.cancel", QwenRealtimeProtocol.cancelResponse().get("type").asString)
    }

    @Test
    fun `sessionUpdate carries nested function tools for the assistant mode`() {
        val payload = QwenRealtimeProtocol.sessionUpdate(
            instructions = "voice persona",
            voice = "longanqian_v3.1",
            tools = listOf(weatherDeclaration()),
        )
        val tools = payload.getAsJsonObject("session").getAsJsonArray("tools")
        assertEquals(1, tools.size())
        val tool = tools[0].asJsonObject
        assertEquals("function", tool.get("type").asString)
        val declaration = tool.getAsJsonObject("function")
        assertEquals("get_weather", declaration.get("name").asString)
        assertEquals("Query city weather", declaration.get("description").asString)
        val parameters = declaration.getAsJsonObject("parameters")
        assertEquals("object", parameters.get("type").asString)
        assertTrue(parameters.getAsJsonObject("properties").has("city"))

        val light = QwenRealtimeProtocol.sessionUpdate(instructions = "voice persona", voice = "longanqian_v3.1")
        assertTrue(!light.getAsJsonObject("session").has("tools"))
    }

    @Test
    fun `parameterless tools still emit a valid object schema`() {
        val payload = QwenRealtimeProtocol.sessionUpdate(
            instructions = "voice persona",
            voice = "longanqian_v3.1",
            tools = listOf(FunctionDeclaration(name = "get_time", description = "")),
        )
        val function = payload.getAsJsonObject("session")
            .getAsJsonArray("tools")[0].asJsonObject
            .getAsJsonObject("function")
        val parameters = function.getAsJsonObject("parameters")
        assertEquals("object", parameters.get("type").asString)
        assertTrue(parameters.has("properties"))
        assertEquals("Call get_time.", function.get("description").asString)
    }

    @Test
    fun `functionCallOutput and createResponse carry the write back contract`() {
        val output = QwenRealtimeProtocol.functionCallOutput("c1", "{\"temperature\":18}")
        assertEquals("conversation.item.create", output.get("type").asString)
        val item = output.getAsJsonObject("item")
        assertEquals("function_call_output", item.get("type").asString)
        assertEquals("c1", item.get("call_id").asString)
        assertEquals("{\"temperature\":18}", item.get("output").asString)

        val trigger = QwenRealtimeProtocol.createResponse()
        assertEquals("response.create", trigger.get("type").asString)
    }

    @Test
    fun `appendImage builds input_image_buffer_append event`() {
        val imageEvent = QwenRealtimeProtocol.appendImage("/9j/4AAQSkZJRgABAQ==")
        assertEquals("input_image_buffer.append", imageEvent.get("type").asString)
        assertEquals("/9j/4AAQSkZJRgABAQ==", imageEvent.get("image").asString)
        assertTrue(imageEvent.get("event_id").asString.startsWith("event_"))
    }

    @Test
    fun `parse maps server events including text plus stash and turn_invalid`() {
        fun event(json: String) = QwenRealtimeProtocol.parse(JsonParser.parseString(json).asJsonObject)

        assertTrue(event("""{"type":"session.created"}""") is QwenRealtimeEvent.Ignored)
        assertTrue(event("""{"type":"session.updated"}""") is QwenRealtimeEvent.SessionUpdated)
        assertTrue(event("""{"type":"input_audio_buffer.speech_started"}""") is QwenRealtimeEvent.SpeechStarted)

        val invalidStopped = event(
            """{"type":"input_audio_buffer.speech_stopped","item_id":"u0","reason":"turn_invalid"}""",
        ) as QwenRealtimeEvent.SpeechStopped
        assertEquals("u0", invalidStopped.itemId)
        assertTrue(invalidStopped.turnInvalid)

        val committed = event("""{"type":"input_audio_buffer.committed","item_id":"u1"}""")
        assertEquals("u1", (committed as QwenRealtimeEvent.TurnCommitted).itemId)

        // 官方规范：实时预览句子 = text + stash
        val delta = event(
            """{"type":"conversation.item.input_audio_transcription.delta","text":"你好","stash":"世界"}""",
        )
        assertEquals("你好世界", (delta as QwenRealtimeEvent.UserTranscriptDelta).text)

        val stashOnly = event(
            """{"type":"conversation.item.input_audio_transcription.delta","text":"","stash":"今天天气"}""",
        )
        assertEquals("今天天气", (stashOnly as QwenRealtimeEvent.UserTranscriptDelta).text)

        val transcript = event(
            """{"type":"conversation.item.input_audio_transcription.completed","transcript":"你好世界"}""",
        )
        assertEquals("你好世界", (transcript as QwenRealtimeEvent.UserTranscript).transcript)

        assertTrue(event("""{"type":"response.created"}""") is QwenRealtimeEvent.ResponseCreated)

        val assistantDelta = event("""{"type":"response.audio_transcript.delta","delta":"哈"}""")
        assertEquals("哈", (assistantDelta as QwenRealtimeEvent.AssistantTranscriptDelta).text)

        val textDelta = event("""{"type":"response.text.delta","delta":"纯文本"}""")
        assertEquals("纯文本", (textDelta as QwenRealtimeEvent.AssistantTranscriptDelta).text)

        val assistantDone = event("""{"type":"response.audio_transcript.done","transcript":"哈哈"}""")
        assertEquals("哈哈", (assistantDone as QwenRealtimeEvent.AssistantTranscriptDone).transcript)

        val toolCallItem = event(
            """{"type":"response.output_item.added","item":{"type":"function_call","call_id":"c1","name":"get_weather"}}""",
        )
        assertEquals("c1", (toolCallItem as QwenRealtimeEvent.ToolCallStarted).callId)
        assertEquals("get_weather", toolCallItem.name)

        val toolArgsDelta = event(
            """{"type":"response.function_call_arguments.delta","call_id":"c1","delta":"{\"city\":"}""",
        )
        assertEquals("c1", (toolArgsDelta as QwenRealtimeEvent.ToolCallArgumentsDelta).callId)
        assertEquals("{\"city\":", toolArgsDelta.delta)

        val toolCall = event(
            """{"type":"response.function_call_arguments.done","call_id":"c1","name":"get_weather","arguments":"{\"city\":\"杭州\"}"}""",
        )
        assertEquals("c1", (toolCall as QwenRealtimeEvent.ToolCallArgumentsDone).callId)
        assertEquals("get_weather", toolCall.name)
        assertEquals("{\"city\":\"杭州\"}", toolCall.arguments)

        val done = event("""{"type":"response.done","response":{"status":"cancelled"}}""")
        assertEquals("cancelled", (done as QwenRealtimeEvent.ResponseDone).status)

        val error = event("""{"type":"error","error":{"code":"bad","message":"boom"}}""")
        assertEquals("boom", (error as QwenRealtimeEvent.ProtocolError).message)
        assertEquals("bad", error.code)

        assertTrue(event("""{"type":"something.unknown"}""") is QwenRealtimeEvent.Ignored)
    }

    private fun weatherDeclaration() = FunctionDeclaration(
        name = "get_weather",
        description = "Query city weather",
        parameters = Schema(
            type = Type.OBJECT,
            properties = mapOf("city" to Schema(type = Type.STRING)),
            required = listOf("city"),
        ),
    )
}
