package github.ponyhuang.gimi.data.modelaccess.qwen.speech

import com.google.gson.JsonObject
import github.ponyhuang.gimi.core.audio.VoiceAudioFormat
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.AoqSessionSpec
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.AoqTransportEvent
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqTicketClient
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqTransport
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelCapability
import github.ponyhuang.gimi.domain.voice.repository.EndpointStrategy
import github.ponyhuang.gimi.domain.voice.repository.SpeechSynthesizer
import github.ponyhuang.gimi.domain.voice.repository.SynthesisRequest
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 千问 AI 平台实时语音合成（`Qwen-Audio-TTS`）的 AOQ 能力适配器。
 *
 * 采用官方 AOQ SDK v1.4.2 推荐的「外部播放器 + PCM 24kHz Segment 接收侧回调」架构：
 * 1. 向千问 AI 平台 `/api/v1/webrtc/inference` 申请一次性 AOQ `moq` 建连凭证；
 * 2. 订阅 `Audio(AoqTrackModeSegment)` + `Data` 轨，在接收侧 `onReceivedAudioFrame` 按网络全速收取
 *    24 kHz 单声道 PCM16 原始音频，不等待 SDK 播放时钟；
 * 3. `Connected` 后发送 `run-task` → 收到 `task-started` 后发送 `continue-task` 与 `finish-task`；
 * 4. 收到 `task-finished` 且已排队音频块冲刷完毕后立即销毁并归还单例 AOQ 引擎租约，
 *    已交付给下游 `AudioTrack` 队列的 PCM 音频可独立继续播放直至结束。
 */
class DashScopeSynthesizer @Inject constructor(
    private val ticketClient: QwenAoqTicketClient,
    private val aoqTransport: QwenAoqTransport,
) : SpeechSynthesizer {
    override val serviceIds: Set<String> = setOf(DASHSCOPE_SERVICE_ID)
    override val capabilities: Set<ModelCapability> = setOf(ModelCapability.TTS)
    override val endpointStrategy: EndpointStrategy = EndpointStrategy.VendorOwned

    override fun synthesize(request: SynthesisRequest): Flow<ByteArray> = flow {
        val modelId = QwenAudioTtsVoices.synthesisModelFor(request.modelId, request.voiceId)
        val ticket = ticketClient.allocate(
            baseUrl = request.baseUrl,
            model = modelId,
            apiKey = request.apiKey,
            workspaceId = request.workspaceId,
        )
        val session = aoqTransport.openSession(ticket, AoqSessionSpec.Synthesis)
        val taskId = UUID.randomUUID().toString()
        var emitted = false
        val earlyAudio = ArrayList<ByteArray>()
        try {
            val events = session.events()
            val started = withContext(Dispatchers.IO) {
                withTimeoutOrNull(TASK_START_TIMEOUT_MS.milliseconds) taskStart@{
                    var runTaskSent = false
                    for (event in events) {
                        when (event) {
                            AoqTransportEvent.Connected -> {
                                if (!runTaskSent) {
                                    runTaskSent = true
                                    session.sendData(runTaskPayload(taskId, modelId, request))
                                }
                            }
                            is AoqTransportEvent.DataMessage -> when (event.payload.dashScopeEventName()) {
                                DASHSCOPE_EVENT_TASK_STARTED -> {
                                    session.sendData(continueTaskPayload(taskId, request.text))
                                    session.sendData(finishTaskPayload(taskId))
                                    return@taskStart true
                                }
                                DASHSCOPE_EVENT_TASK_FAILED -> throw event.payload.toDashScopeTaskException()
                                else -> Unit
                            }
                            is AoqTransportEvent.DownlinkAudio -> {
                                if (event.pcm16.isNotEmpty()) earlyAudio.add(event.pcm16)
                            }
                            is AoqTransportEvent.Failure -> throw event.error
                            AoqTransportEvent.Closed -> return@taskStart false
                        }
                    }
                    false
                }
            }
            when (started) {
                null -> throw IOException("等待语音合成任务启动超时")
                false -> throw IOException("语音合成连接提前关闭")
                else -> Unit
            }

            for (chunk in earlyAudio) {
                emitted = true
                emit(chunk)
            }
            earlyAudio.clear()

            eventsLoop@ for (event in events) {
                when (event) {
                    is AoqTransportEvent.DataMessage -> when (event.payload.dashScopeEventName()) {
                        DASHSCOPE_EVENT_TASK_FINISHED -> {
                            // Data 轨与 Audio 轨在 QUIC 中分轨传输：排空此刻已在本地通道排队的尾帧后再退出。
                            while (true) {
                                val trailing = events.tryReceive().getOrNull() ?: break
                                if (trailing is AoqTransportEvent.DownlinkAudio && trailing.pcm16.isNotEmpty()) {
                                    emitted = true
                                    emit(trailing.pcm16)
                                } else if (trailing is AoqTransportEvent.Failure) {
                                    throw trailing.error
                                }
                            }
                            break@eventsLoop
                        }
                        DASHSCOPE_EVENT_TASK_FAILED -> throw event.payload.toDashScopeTaskException()
                        else -> Unit
                    }
                    is AoqTransportEvent.DownlinkAudio -> {
                        if (event.pcm16.isNotEmpty()) {
                            emitted = true
                            emit(event.pcm16)
                        }
                    }
                    is AoqTransportEvent.Failure -> throw event.error
                    AoqTransportEvent.Closed -> throw IOException("语音合成连接提前关闭")
                    AoqTransportEvent.Connected -> Unit
                }
            }
            if (!emitted) throw IOException("语音合成未返回音频数据")
        } finally {
            session.close()
        }
    }

    private fun runTaskPayload(taskId: String, modelId: String, request: SynthesisRequest): JsonObject {
        val parameters = JsonObject().apply {
            addProperty("text_type", TEXT_TYPE_PLAIN)
            addProperty("voice", request.voiceId)
            addProperty("format", AUDIO_FORMAT_PCM)
            addProperty("sample_rate", VoiceAudioFormat.OUTPUT_SAMPLE_RATE_HZ)
            addProperty("volume", DEFAULT_VOLUME)
            addProperty("rate", DEFAULT_RATE)
            addProperty("pitch", DEFAULT_PITCH)
        }
        val payload = JsonObject().apply {
            addProperty("task_group", DASHSCOPE_TASK_GROUP_AUDIO)
            addProperty("task", TASK_TTS)
            addProperty("function", FUNCTION_SPEECH_SYNTHESIZER)
            addProperty("model", modelId)
            add("parameters", parameters)
            add("input", JsonObject())
        }
        return dashScopeControlEvent(DASHSCOPE_ACTION_RUN_TASK, taskId, payload)
    }

    private fun continueTaskPayload(taskId: String, text: String): JsonObject =
        dashScopeControlEvent(
            action = DASHSCOPE_ACTION_CONTINUE_TASK,
            taskId = taskId,
            payload = JsonObject().apply {
                add("input", JsonObject().apply { addProperty("text", text) })
            },
        )

    private fun finishTaskPayload(taskId: String): JsonObject = dashScopeControlEvent(
        action = DASHSCOPE_ACTION_FINISH_TASK,
        taskId = taskId,
        payload = JsonObject().apply { add("input", JsonObject()) },
    )

    private companion object {
        const val TEXT_TYPE_PLAIN = "PlainText"
        const val AUDIO_FORMAT_PCM = "pcm"
        const val DEFAULT_VOLUME = 50
        const val DEFAULT_RATE = 1.0
        const val DEFAULT_PITCH = 1.0
        const val TASK_TTS = "tts"
        const val FUNCTION_SPEECH_SYNTHESIZER = "SpeechSynthesizer"
        const val TASK_START_TIMEOUT_MS = 15_000L
    }
}
