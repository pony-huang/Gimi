package github.ponyhuang.gimi.data.modelaccess.qwen.realtime

import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.Role
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import github.ponyhuang.gimi.data.modelaccess.shared.qwenFunctionToolArray
import java.util.UUID
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString

/**
 * 千问 AI 平台 Realtime（`Qwen-Omni-Realtime` 与 `Qwen-Audio-Realtime`）的 AOQ Data 轨事件协议。
 *
 * 在 AOQ（AI over QUIC）接入下，音视频媒体与控制事件分轨传输：
 * - 上下行音频直接走 AOQ Audio 媒体轨（Opus 16 kHz 上行 / Opus 24 kHz 下行），不再通过 Data 轨发音频帧。
 * - `session.update` 按模型族区分：
 *   - `Qwen-Omni-Realtime`（`qwen3.8-omni-*` / `qwen3.5-omni-*`）：启用 `semantic_vad` 语义判轮，
 *     显式开启 `input_audio_transcription`（`qwen3-asr-flash-realtime`），并声明 16k 输入 / 24k 输出采样率。
 *   - `Qwen-Audio-Realtime`（`qwen-audio-3.1-*` / `qwen-audio-3.0-*`）：启用官方推荐的 `smart_turn_v2`
 *     智能上下文语义判轮。
 * - 用户侧实时转写增量拼接 `text + stash`，确保首字开口即实时上屏；`smart_turn_v2` 判定为无意义插话时
 *   会在 `input_audio_buffer.speech_stopped` 中携带 `reason = "turn_invalid"`。
 */
internal object QwenRealtimeProtocol {

    /** 角色切换只更新指令，保留音色、音频配置与服务端上下文。 */
    fun instructionsUpdate(instructions: String): JsonObject = JsonObject().apply {
        addProperty("type", CLIENT_SESSION_UPDATE)
        add("session", JsonObject().apply { addProperty("instructions", instructions) })
    }

    /**
     * 构建消息类型的 [CLIENT_ITEM_CREATE] 事件。
     * 用户消息文本使用 `input_text`；助手消息使用 `output_text`；系统消息使用 `input_text`。
     */
    fun createMessageItem(
        content: Content,
        itemId: String? = null,
        previousItemId: String? = null,
    ): JsonObject {
        val roleStr = when (content.role) {
            Role.USER -> "user"
            Role.MODEL -> "assistant"
            Role.SYSTEM -> "system"
            else -> throw IllegalArgumentException("Unsupported role for realtime conversation item: ${content.role}")
        }
        val parts = JsonArray()
        content.parts.forEach { part ->
            if (part.thought == true) return@forEach
            if (part.text != null) {
                parts.add(
                    JsonObject().apply {
                        addProperty("type", if (roleStr == "assistant") "output_text" else "input_text")
                        addProperty("text", part.text)
                    },
                )
            }
        }
        require(parts.size() > 0) { "Message item content parts must not be empty" }
        return JsonObject().apply {
            addProperty("type", CLIENT_ITEM_CREATE)
            if (previousItemId != null) {
                addProperty("previous_item_id", previousItemId)
            }
            add(
                "item",
                JsonObject().apply {
                    if (itemId != null) {
                        addProperty("id", itemId)
                    }
                    addProperty("type", "message")
                    addProperty("role", roleStr)
                    add("content", parts)
                },
            )
        }
    }

    /**
     * 将会话历史转为 [CLIENT_ITEM_CREATE] 客户端事件列表，用于在新全双工会话初始化时注入历史上下文。
     */
    fun historyMessages(history: List<Content>): List<JsonObject> = history.mapNotNull { content ->
        val filteredParts = content.parts.filter { part ->
            part.thought != true && part.text != null
        }
        if (filteredParts.isEmpty()) {
            null
        } else {
            runCatching { createMessageItem(content.copy(parts = filteredParts)) }.getOrNull()
        }
    }

    // —— 客户端事件类型 ——

    private const val CLIENT_SESSION_UPDATE = "session.update"
    private const val CLIENT_APPEND_AUDIO = "input_audio_buffer.append"
    private const val CLIENT_APPEND_IMAGE = "input_image_buffer.append"
    private const val CLIENT_COMMIT_AUDIO = "input_audio_buffer.commit"
    private const val CLIENT_CLEAR_AUDIO = "input_audio_buffer.clear"
    private const val CLIENT_CANCEL_RESPONSE = "response.cancel"
    private const val CLIENT_ITEM_CREATE = "conversation.item.create"
    private const val CLIENT_CREATE_RESPONSE = "response.create"

    // —— 服务端事件类型 ——

    private const val SERVER_SESSION_UPDATED = "session.updated"
    private const val SERVER_SPEECH_STARTED = "input_audio_buffer.speech_started"
    private const val SERVER_SPEECH_STOPPED = "input_audio_buffer.speech_stopped"
    private const val SERVER_BUFFER_COMMITTED = "input_audio_buffer.committed"
    private const val SERVER_INPUT_TRANSCRIPT_DELTA = "conversation.item.input_audio_transcription.delta"
    private const val SERVER_INPUT_TRANSCRIPT_COMPLETED = "conversation.item.input_audio_transcription.completed"
    private const val SERVER_RESPONSE_CREATED = "response.created"
    private const val SERVER_ITEM_ADDED = "response.output_item.added"
    private const val SERVER_AUDIO_DELTA = "response.audio.delta"
    private const val SERVER_TRANSCRIPT_DELTA = "response.audio_transcript.delta"
    private const val SERVER_TRANSCRIPT_DONE = "response.audio_transcript.done"
    private const val SERVER_TEXT_DELTA = "response.text.delta"
    private const val SERVER_TEXT_DONE = "response.text.done"
    private const val SERVER_FUNCTION_CALL_ARGS_DELTA = "response.function_call_arguments.delta"
    private const val SERVER_FUNCTION_CALL_DONE = "response.function_call_arguments.done"
    private const val SERVER_RESPONSE_DONE = "response.done"
    private const val SERVER_ERROR = "error"

    private const val OMNI_ASR_TRANSCRIPTION_MODEL = "qwen3-asr-flash-realtime"
    private const val TURN_DETECTION_SEMANTIC_VAD = "semantic_vad"
    private const val TURN_DETECTION_SMART_TURN_V2 = "smart_turn_v2"
    private const val REASON_TURN_INVALID = "turn_invalid"
    private const val DEFAULT_VAD_THRESHOLD = 0.5
    private const val DEFAULT_SILENCE_DURATION_MS = 800

    /**
     * 构建会话初始化配置；AOQ 连接建立后发送一次，`session.updated` 确认前不允许开启 Audio 媒体轨上行。
     *
     * @param instructions 系统人设指令。
     * @param voice 会话合成音色 ID。
     * @param tools 可选 Function Calling 工具声明列表。
     * @param modelId 当前 Realtime 模型 ID；默认按 Audio 3.1 处理，传入 `qwen3.8-omni-*` / `qwen3.5-omni-*`
     *   时生成 Omni 专属的 `semantic_vad` 与音频输入输出配置。
     * @param serverTurnDetection 是否启用服务端语义判轮（默认开启；置 false 时退回 `turn_detection = null` 手动模式）。
     */
    fun sessionUpdate(
        instructions: String,
        voice: String,
        tools: List<FunctionDeclaration> = emptyList(),
        modelId: String = "qwen-audio-3.1-realtime-plus",
        serverTurnDetection: Boolean = true,
    ): JsonObject {
        val isOmni = QwenRealtimeVoices.isOmniRealtimeModel(modelId)
        val session = if (isOmni) {
            buildOmniSessionConfig(
                modelId = modelId,
                instructions = instructions,
                voice = voice,
                tools = tools,
                serverTurnDetection = serverTurnDetection,
            )
        } else {
            buildAudioSessionConfig(
                instructions = instructions,
                voice = voice,
                tools = tools,
                serverTurnDetection = serverTurnDetection,
            )
        }
        return JsonObject().apply {
            addProperty("type", CLIENT_SESSION_UPDATE)
            add("session", session)
        }
    }

    private fun buildOmniSessionConfig(
        modelId: String,
        instructions: String,
        voice: String,
        tools: List<FunctionDeclaration>,
        serverTurnDetection: Boolean,
    ): JsonObject = JsonObject().apply {
        add(
            "modalities",
            JsonArray().apply {
                add("text")
                add("audio")
            },
        )
        addProperty("voice", voice)
        addProperty("instructions", instructions)
        add(
            "audio",
            JsonObject().apply {
                add(
                    "input",
                    JsonObject().apply {
                        add(
                            "format",
                            JsonObject().apply {
                                addProperty("type", "pcm")
                                addProperty("sample_rate", 16_000)
                            },
                        )
                    },
                )
                add(
                    "output",
                    JsonObject().apply {
                        add(
                            "format",
                            JsonObject().apply {
                                addProperty("type", "pcm")
                                addProperty("sample_rate", 24_000)
                            },
                        )
                        // Qwen3.8-Omni 官方推荐使用 session.audio.output.voice，同时保留顶层 voice 兼容。
                        if (QwenRealtimeVoices.isOmni38Model(modelId)) {
                            addProperty("voice", voice)
                        }
                    },
                )
            },
        )
        add(
            "input_audio_transcription",
            JsonObject().apply {
                addProperty("model", OMNI_ASR_TRANSCRIPTION_MODEL)
            },
        )
        if (serverTurnDetection) {
            add(
                "turn_detection",
                JsonObject().apply {
                    addProperty("type", TURN_DETECTION_SEMANTIC_VAD)
                    addProperty("threshold", DEFAULT_VAD_THRESHOLD)
                    addProperty("silence_duration_ms", DEFAULT_SILENCE_DURATION_MS)
                },
            )
        } else {
            add("turn_detection", JsonNull.INSTANCE)
        }
        if (tools.isNotEmpty()) add("tools", qwenFunctionToolArray(tools))
    }

    private fun buildAudioSessionConfig(
        instructions: String,
        voice: String,
        tools: List<FunctionDeclaration>,
        serverTurnDetection: Boolean,
    ): JsonObject = JsonObject().apply {
        add(
            "modalities",
            JsonArray().apply {
                add("audio")
                add("text")
            },
        )
        addProperty("voice", voice)
        addProperty("instructions", instructions)
        addProperty("input_audio_format", "pcm")
        addProperty("output_audio_format", "pcm")
        if (serverTurnDetection) {
            add(
                "turn_detection",
                JsonObject().apply {
                    addProperty("type", TURN_DETECTION_SMART_TURN_V2)
                    addProperty("threshold", DEFAULT_VAD_THRESHOLD)
                },
            )
        } else {
            add("turn_detection", JsonNull.INSTANCE)
        }
        if (tools.isNotEmpty()) add("tools", qwenFunctionToolArray(tools))
    }

    /** 构建 Data 轨 Base64 音频追加事件（供手动补偿或兼容测试使用）。 */
    fun appendAudio(pcm16k: ByteArray): JsonObject = JsonObject().apply {
        addProperty("event_id", nextEventId())
        addProperty("type", CLIENT_APPEND_AUDIO)
        addProperty("audio", pcm16k.toByteString().base64())
    }

    /** 构建 `Qwen-Omni-Realtime` 的 Data 轨单张 JPEG 图片输入事件（Base64 编码后须 `<= 256 KB`）。 */
    fun appendImage(base64Jpeg: String): JsonObject = JsonObject().apply {
        addProperty("event_id", nextEventId())
        addProperty("type", CLIENT_APPEND_IMAGE)
        addProperty("image", base64Jpeg)
    }

    /** 清空尚未提交的服务端输入音频缓冲区。 */
    fun clearAudioBuffer(): JsonObject = JsonObject().apply {
        addProperty("event_id", nextEventId())
        addProperty("type", CLIENT_CLEAR_AUDIO)
    }

    /** 提交当前输入音频（及关联的 `input_image_buffer`）缓冲区。 */
    fun commitAudioBuffer(): JsonObject = JsonObject().apply {
        addProperty("event_id", nextEventId())
        addProperty("type", CLIENT_COMMIT_AUDIO)
    }

    /**
     * 写回一次工具执行结果；[outputJson] 为 JSON 字符串，回执项以 `call_id` 关联
     * 服务端上下文中的 `function_call` 项。
     */
    fun functionCallOutput(callId: String, outputJson: String): JsonObject = JsonObject().apply {
        addProperty("type", CLIENT_ITEM_CREATE)
        add(
            "item",
            JsonObject().apply {
                addProperty("type", "function_call_output")
                addProperty("call_id", callId)
                addProperty("output", outputJson)
            },
        )
    }

    /** 触发服务端基于已提交的输入或工具结果生成响应。 */
    fun createResponse(): JsonObject = JsonObject().apply {
        addProperty("type", CLIENT_CREATE_RESPONSE)
    }

    /** 手动判轮结束：先提交音频缓冲区，再显式请求模型响应。 */
    fun commitAudioTurn(): List<JsonObject> = listOf(
        commitAudioBuffer(),
        createResponse(),
    )

    /** 取消服务端正在生成的响应。 */
    fun cancelResponse(): JsonObject = JsonObject().apply {
        addProperty("type", CLIENT_CANCEL_RESPONSE)
    }

    /** 解析一帧服务端 Data 轨 JSON；未知事件向前兼容地忽略。 */
    fun parse(payload: JsonObject): QwenRealtimeEvent {
        val type = payload.stringOrNull("type") ?: return QwenRealtimeEvent.Ignored
        return when (type) {
            SERVER_SESSION_UPDATED -> QwenRealtimeEvent.SessionUpdated
            SERVER_SPEECH_STARTED -> QwenRealtimeEvent.SpeechStarted
            SERVER_SPEECH_STOPPED -> QwenRealtimeEvent.SpeechStopped(
                itemId = payload.stringOrNull("item_id"),
                turnInvalid = payload.stringOrNull("reason") == REASON_TURN_INVALID,
            )
            SERVER_BUFFER_COMMITTED -> QwenRealtimeEvent.TurnCommitted(payload.stringOrNull("item_id"))
            SERVER_INPUT_TRANSCRIPT_DELTA -> {
                // 官方规范：实时预览句子 = text（已确认前缀）+ stash（预识别后缀）。
                val confirmed = payload.rawString("text")
                val stash = payload.rawString("stash")
                QwenRealtimeEvent.UserTranscriptDelta(confirmed + stash)
            }
            SERVER_INPUT_TRANSCRIPT_COMPLETED -> QwenRealtimeEvent.UserTranscript(
                payload.rawString("transcript"),
            )
            SERVER_RESPONSE_CREATED -> QwenRealtimeEvent.ResponseCreated
            SERVER_AUDIO_DELTA -> QwenRealtimeEvent.AudioDelta(
                payload.rawString("delta").decodeBase64()?.toByteArray() ?: ByteArray(0),
            )
            SERVER_TRANSCRIPT_DELTA, SERVER_TEXT_DELTA -> QwenRealtimeEvent.AssistantTranscriptDelta(
                payload.rawString("delta"),
            )
            SERVER_TRANSCRIPT_DONE -> QwenRealtimeEvent.AssistantTranscriptDone(
                payload.rawString("transcript"),
            )
            SERVER_TEXT_DONE -> QwenRealtimeEvent.AssistantTranscriptDone(
                payload.rawString("text"),
            )
            SERVER_ITEM_ADDED -> parseItemAdded(payload.get("item") as? JsonObject)
            SERVER_FUNCTION_CALL_ARGS_DELTA -> QwenRealtimeEvent.ToolCallArgumentsDelta(
                callId = payload.rawString("call_id"),
                delta = payload.rawString("delta"),
            )
            SERVER_FUNCTION_CALL_DONE -> QwenRealtimeEvent.ToolCallArgumentsDone(
                callId = payload.rawString("call_id"),
                name = payload.stringOrNull("name"),
                arguments = payload.stringOrNull("arguments"),
            )
            SERVER_RESPONSE_DONE -> QwenRealtimeEvent.ResponseDone(
                (payload.get("response") as? JsonObject)?.stringOrNull("status"),
            )
            SERVER_ERROR -> {
                val error = payload.get("error") as? JsonObject
                QwenRealtimeEvent.ProtocolError(
                    message = error?.stringOrNull("message") ?: "未知服务端错误",
                    code = error?.stringOrNull("code"),
                )
            }
            else -> QwenRealtimeEvent.Ignored
        }
    }

    private fun parseItemAdded(item: JsonObject?): QwenRealtimeEvent {
        if (item == null) return QwenRealtimeEvent.Ignored
        return when (item.stringOrNull("type")) {
            "function_call" -> QwenRealtimeEvent.ToolCallStarted(
                callId = item.rawString("call_id"),
                name = item.rawString("name"),
            )
            else -> QwenRealtimeEvent.Ignored
        }
    }

    private fun nextEventId(): String = "event_" + UUID.randomUUID().toString().replace("-", "")

    private fun JsonObject.stringOrNull(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.rawString(key: String): String =
        stringOrNull(key).orEmpty()
}

/** 服务端事件的内核映射；模型层据此驱动 [com.google.adk.kt.models.LlmResponse] 输出。 */
internal sealed interface QwenRealtimeEvent {

    /** 会话配置已生效；此后才允许开启 AOQ Audio 媒体轨上行。 */
    data object SessionUpdated : QwenRealtimeEvent

    /** 服务端 VAD 检测到用户开始说话；进入静默窗口、清空播放缓冲并通知编排层停播。 */
    data object SpeechStarted : QwenRealtimeEvent

    /**
     * 服务端 VAD 检测到用户停止说话。
     *
     * @property itemId 关联的用户消息项 ID。
     * @property turnInvalid `smart_turn_v2` 判定为无语义插话（不触发提交或响应）时为 true。
     */
    data class SpeechStopped(
        val itemId: String?,
        val turnInvalid: Boolean,
    ) : QwenRealtimeEvent

    /**
     * 用户输入已提交成轮；编排层据此推进「思考中」。
     *
     * @property itemId 创建的用户消息项 ID。
     */
    data class TurnCommitted(val itemId: String?) : QwenRealtimeEvent

    /**
     * 用户语音转写的实时累计预览（`text + stash`），供用户侧字幕即时替换渲染。
     *
     * @property text 当前整句的最新识别预览文本。
     */
    data class UserTranscriptDelta(val text: String) : QwenRealtimeEvent

    /**
     * 用户语音的服务端转写终稿（整句），供用户侧字幕与历史落库。
     *
     * @property transcript 定稿后的完整用户转写文本。
     */
    data class UserTranscript(val transcript: String) : QwenRealtimeEvent

    /** 一条响应开始；静默窗口在此解除，下行音频恢复播放。 */
    data object ResponseCreated : QwenRealtimeEvent

    /** 兼容 Data 轨音频增量（AOQ 常规路径下音频直接由 Audio 媒体轨回调提供）。 */
    class AudioDelta(val pcm24k: ByteArray) : QwenRealtimeEvent

    /**
     * 助手回复转写增量，供助手侧字幕流式展示。
     *
     * @property text 本次新增的助手文本切片。
     */
    data class AssistantTranscriptDelta(val text: String) : QwenRealtimeEvent

    /**
     * 助手回复转写终稿（完整文本）；已有增量时忽略，防字幕重复。
     *
     * @property transcript 整条响应的完整助手文本。
     */
    data class AssistantTranscriptDone(val transcript: String) : QwenRealtimeEvent

    /**
     * 工具调用输出项开始（`function_call` item）；完整参数随后经参数增量/完成事件到达。
     *
     * @property callId 函数调用唯一标识。
     * @property name 目标工具函数声明名。
     */
    data class ToolCallStarted(val callId: String, val name: String) : QwenRealtimeEvent

    /**
     * 工具调用参数增量；按 `callId` 累积，`arguments.done` 到达前不作执行依据。
     *
     * @property callId 函数调用唯一标识。
     * @property delta 参数 JSON 字符串片段。
     */
    data class ToolCallArgumentsDelta(val callId: String, val delta: String) : QwenRealtimeEvent

    /**
     * 工具调用参数接收完成；`arguments` 为完整参数 JSON，缺失时以累积增量为准。
     *
     * @property callId 函数调用唯一标识。
     * @property name 可选的工具函数名称。
     * @property arguments 完整参数 JSON 字符串。
     */
    data class ToolCallArgumentsDone(
        val callId: String,
        val name: String?,
        val arguments: String?,
    ) : QwenRealtimeEvent

    /**
     * 一条响应结束；`status` 为 `completed` / `cancelled` / `failed`。
     *
     * @property status 服务端响应终态字符串。
     */
    data class ResponseDone(val status: String?) : QwenRealtimeEvent

    /**
     * 协议级错误。
     *
     * @property message 服务端返回的错误说明。
     * @property code 服务端错误码。
     */
    data class ProtocolError(val message: String, val code: String?) : QwenRealtimeEvent

    /** 未知或与本链路无关的事件，向前兼容地忽略。 */
    data object Ignored : QwenRealtimeEvent
}
