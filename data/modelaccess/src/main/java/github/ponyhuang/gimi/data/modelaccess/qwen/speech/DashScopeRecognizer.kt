package github.ponyhuang.gimi.data.modelaccess.qwen.speech

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.AoqSessionSpec
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.AoqTransportEvent
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqSession
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqTicketClient
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqTransport
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelCapability
import github.ponyhuang.gimi.domain.voice.model.SpeechContextRole
import github.ponyhuang.gimi.domain.voice.repository.EndpointStrategy
import github.ponyhuang.gimi.domain.voice.repository.QWEN_SPEECH_SERVICE_ID
import github.ponyhuang.gimi.domain.voice.repository.RecognitionEvent
import github.ponyhuang.gimi.domain.voice.repository.RecognitionRequest
import github.ponyhuang.gimi.domain.voice.repository.SpeechRecognizer
import github.ponyhuang.gimi.domain.voice.repository.StreamingSpeechRecognizer
import github.ponyhuang.gimi.domain.voice.repository.VoiceHandshakeException
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.ByteString.Companion.toByteString

/** 千问语音服务标识；单一事实源为 [QWEN_SPEECH_SERVICE_ID]，与模型目录中的服务 ID 一致。 */
internal const val DASHSCOPE_SERVICE_ID = QWEN_SPEECH_SERVICE_ID

/**
 * 千问 AI 平台语音识别（`qwen-audio-asr-message` / `qwen-audio-*-asr-flash-streaming`）的 AOQ 协议内核。
 *
 * 交互流程（遵循官方《AOQ 语音输入法》业务自采集方案）：
 * 1. 向千问 AI 平台 `/api/v1/webrtc/inference` 申请一次性 AOQ `moq` 建连凭证；
 * 2. 声明发布 `[Audio, Data]` 轨、订阅 `[Data]` 轨，并保持媒体上行关闭（`enableSendMediaStream(Audio, false)`）；
 * 3. `Connected` 后发送 `run-task`，等待 `task-started`（15 秒真实时钟超时兜底）；
 * 4. 通过 Data 轨将本地已采集的 16 kHz 单声道 PCM16 分块封装为 `input_audio_buffer.append` Base64 JSON 倍速上行，
 *    排空后立即发送 `finish-task`，忽略 `heartbeat = true` 的心跳事件，直至收到 `task-finished` 后销毁引擎归还租约。
 *
 * 失败语义：凭证阶段的 401/403 走 [VoiceHandshakeException]，任务级失败走 [DashScopeTaskException]，均不自动重放。
 */
class DashScopeRecognitionProtocol(
    private val ticketClient: QwenAoqTicketClient,
    private val aoqTransport: QwenAoqTransport,
) {
    /**
     * 执行一次语音识别。
     *
     * @param streaming 是否产出中间结果；关闭时只产出最终文本。
     */
    fun recognize(request: RecognitionRequest, streaming: Boolean): Flow<RecognitionEvent> = flow {
        val ticket = ticketClient.allocate(
            baseUrl = request.baseUrl,
            model = request.modelId,
            apiKey = request.apiKey,
            workspaceId = request.workspaceId,
        )
        val session = aoqTransport.openSession(ticket, AoqSessionSpec.Recognition)
        val taskId = UUID.randomUUID().toString()
        try {
            val events = session.events()
            val sentences = LinkedHashMap<Int, String>()
            var finished = false
            // 任务开启确认必须按真实时钟限时，防止网络半死挂起整个识别协程。
            val started = withContext(Dispatchers.IO) {
                withTimeoutOrNull(TASK_START_TIMEOUT_MS) taskStart@{
                    var runTaskSent = false
                    for (event in events) {
                        when (event) {
                            AoqTransportEvent.Connected -> {
                                if (!runTaskSent) {
                                    runTaskSent = true
                                    session.sendData(runTaskPayload(taskId, request, streaming))
                                }
                            }
                            is AoqTransportEvent.DataMessage -> when (event.payload.dashScopeEventName()) {
                                DASHSCOPE_EVENT_TASK_STARTED -> {
                                    sendAudioOverDataTrack(session, request.pcm16)
                                    session.sendData(finishTaskPayload(taskId))
                                    return@taskStart true
                                }
                                DASHSCOPE_EVENT_TASK_FAILED -> throw event.payload.toDashScopeTaskException()
                                else -> Unit
                            }
                            is AoqTransportEvent.Failure -> throw event.error
                            AoqTransportEvent.Closed -> return@taskStart false
                            is AoqTransportEvent.DownlinkAudio -> Unit
                        }
                    }
                    false
                }
            }
            when (started) {
                null -> throw IOException("等待语音识别任务启动超时")
                false -> throw IOException("语音识别连接提前关闭")
                else -> Unit
            }

            eventsLoop@ for (event in events) {
                when (event) {
                    is AoqTransportEvent.DataMessage -> when (event.payload.dashScopeEventName()) {
                        DASHSCOPE_EVENT_RESULT_GENERATED -> {
                            if (!event.payload.dashScopeIsHeartbeat()) {
                                val text = event.payload.dashScopeSentenceText()
                                if (text.isNotBlank()) {
                                    sentences[event.payload.dashScopeSentenceId()] = text
                                    if (streaming && !event.payload.dashScopeSentenceEnded()) {
                                        emit(RecognitionEvent.Partial(sentences.values.joinToString(separator = "")))
                                    }
                                }
                            }
                        }
                        DASHSCOPE_EVENT_TASK_FINISHED -> {
                            finished = true
                            if (streaming) {
                                val text = sentences.values.filter { it.isNotBlank() }.joinToString(separator = "")
                                if (text.isBlank()) throw IOException("语音识别未返回文本")
                                emit(RecognitionEvent.Final(text))
                            }
                            break@eventsLoop
                        }
                        DASHSCOPE_EVENT_TASK_FAILED -> throw event.payload.toDashScopeTaskException()
                    }
                    is AoqTransportEvent.Failure -> throw event.error
                    AoqTransportEvent.Closed -> {
                        if (!finished) throw IOException("语音识别连接提前关闭")
                    }
                    AoqTransportEvent.Connected, is AoqTransportEvent.DownlinkAudio -> Unit
                }
            }
            if (!streaming) {
                val text = sentences.values.filter { it.isNotBlank() }.joinToString(separator = "")
                if (text.isBlank()) throw IOException("语音识别未返回文本")
                emit(RecognitionEvent.Final(text))
            }
        } finally {
            session.close()
        }
    }

    private fun runTaskPayload(
        taskId: String,
        request: RecognitionRequest,
        streaming: Boolean,
    ): JsonObject {
        val parameters = JsonObject().apply {
            addProperty("format", "pcm")
            addProperty("sample_rate", request.sampleRateHz)
            addProperty("keep_dialect", false)
            // 手机麦克风为近讲场景；显式声明近场 VAD 模型提升近场识别准确率。
            addProperty("vad_model", VAD_MODEL_NEAR_MEETING)
            if (!isStreamingModel(request.modelId)) {
                addProperty("intermediate_result_enabled", streaming)
                addProperty("disfluency_removal_enabled", false)
            }
        }
        val input = JsonObject()
        if (request.context.isNotEmpty()) {
            input.add("context", contextArray(request))
        }
        val payload = JsonObject().apply {
            addProperty("task_group", DASHSCOPE_TASK_GROUP_AUDIO)
            addProperty("task", TASK_ASR)
            addProperty("function", FUNCTION_RECOGNITION)
            addProperty("model", request.modelId)
            add("parameters", parameters)
            add("input", input)
        }
        return dashScopeControlEvent(DASHSCOPE_ACTION_RUN_TASK, taskId, payload)
    }

    private fun contextArray(request: RecognitionRequest): JsonArray {
        val array = JsonArray()
        request.context.forEach { message ->
            val isUser = message.role == SpeechContextRole.User
            array.add(
                JsonObject().apply {
                    addProperty("role", if (isUser) ROLE_USER else ROLE_ASSISTANT)
                    add(
                        "content",
                        JsonArray().apply {
                            add(
                                JsonObject().apply {
                                    addProperty("type", if (isUser) TYPE_INPUT_TEXT else TYPE_TEXT)
                                    addProperty("text", message.text)
                                },
                            )
                        },
                    )
                },
            )
        }
        return array
    }

    private fun finishTaskPayload(taskId: String): JsonObject = dashScopeControlEvent(
        action = DASHSCOPE_ACTION_FINISH_TASK,
        taskId = taskId,
        payload = JsonObject().apply { add("input", JsonObject()) },
    )

    private suspend fun sendAudioOverDataTrack(session: QwenAoqSession, pcm16: ByteArray) {
        var offset = 0
        while (offset < pcm16.size) {
            val end = minOf(offset + AUDIO_CHUNK_BYTES, pcm16.size)
            val chunk = pcm16.copyOfRange(offset, end)
            val appendEvent = JsonObject().apply {
                addProperty("type", AOQ_ASR_APPEND_AUDIO_TYPE)
                addProperty("event_id", "event_" + UUID.randomUUID())
                addProperty("audio", chunk.toByteString().base64())
            }
            session.sendData(appendEvent)
            offset = end
        }
    }

    private fun isStreamingModel(modelId: String): Boolean =
        modelId.endsWith(STREAMING_MODEL_SUFFIX)

    private companion object {
        const val VAD_MODEL_NEAR_MEETING = "near_meeting_16k"
        const val TASK_ASR = "asr"
        const val FUNCTION_RECOGNITION = "recognition"
        const val ROLE_USER = "user"
        const val ROLE_ASSISTANT = "assistant"
        const val TYPE_INPUT_TEXT = "input_text"
        const val TYPE_TEXT = "text"
        const val AOQ_ASR_APPEND_AUDIO_TYPE = "input_audio_buffer.append"
        /** 单次 Data 轨音频分块上限：16 KB 原始 PCM16（Base64 约 21.8 KB，远低于 QUIC Data 帧上限）。 */
        const val AUDIO_CHUNK_BYTES = 16 * 1024
        const val STREAMING_MODEL_SUFFIX = "-streaming"
        const val TASK_START_TIMEOUT_MS = 15_000L
    }
}

/**
 * 千问一次性语音识别能力（关闭中间结果，识别完成后返回整段最终文本）。
 */
class DashScopeOneShotRecognizer @Inject constructor(
    private val protocol: DashScopeRecognitionProtocol,
) : SpeechRecognizer {
    override val serviceIds: Set<String> = setOf(DASHSCOPE_SERVICE_ID)
    override val capabilities: Set<ModelCapability> = setOf(ModelCapability.STT)
    override val endpointStrategy: EndpointStrategy = EndpointStrategy.VendorOwned

    override suspend fun recognize(request: RecognitionRequest): String =
        protocol.recognize(request, streaming = false)
            .filterIsInstance<RecognitionEvent.Final>()
            .last()
            .text
}

/**
 * 千问流式语音识别能力（开启中间结果，逐句产出实时猜测与最终结果）。
 */
class DashScopeStreamingRecognizer @Inject constructor(
    private val protocol: DashScopeRecognitionProtocol,
) : StreamingSpeechRecognizer {
    override val serviceIds: Set<String> = setOf(DASHSCOPE_SERVICE_ID)
    override val capabilities: Set<ModelCapability> = setOf(ModelCapability.STT)
    override val endpointStrategy: EndpointStrategy = EndpointStrategy.VendorOwned

    override fun recognize(request: RecognitionRequest): Flow<RecognitionEvent> =
        protocol.recognize(request, streaming = true)
}
