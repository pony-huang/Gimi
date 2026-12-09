@file:OptIn(com.google.adk.kt.annotations.ExperimentalLiveApi::class)

package github.ponyhuang.gimi.data.modelaccess.qwen.realtime

import android.util.Log
import com.google.adk.kt.models.LiveConnection
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.LlmResponse
import com.google.adk.kt.models.Model
import com.google.adk.kt.models.RealtimeInput
import com.google.adk.kt.types.Blob
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FunctionCall
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import com.google.adk.kt.types.Transcription
import com.google.gson.JsonObject
import github.ponyhuang.gimi.core.common.concurrent.cancellationAwareRunCatching
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.AoqSessionSpec
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.AoqTransportEvent
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqSession
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqTicketClient
import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqTransport
import github.ponyhuang.gimi.data.modelaccess.shared.RealtimeManualInputSink
import github.ponyhuang.gimi.data.modelaccess.shared.RealtimeResponseDisposition
import github.ponyhuang.gimi.data.modelaccess.shared.RealtimeToolCallBuffer
import github.ponyhuang.gimi.data.modelaccess.shared.parseFunctionArguments
import github.ponyhuang.gimi.data.modelaccess.shared.realtimeResponseDisposition
import github.ponyhuang.gimi.domain.voice.repository.RealtimeFunctionCallSink
import github.ponyhuang.gimi.domain.voice.repository.RealtimeInstructionSink
import github.ponyhuang.gimi.domain.voice.repository.RealtimeTurnControlSink
import github.ponyhuang.gimi.domain.voice.repository.VoiceAudioMarkers
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 千问 AI 平台（`Qwen-Omni-Realtime` 与 `Qwen-Audio-Realtime`）的 AOQ 原生实时语音模型。
 *
 * 关键架构与时序：
 * 1. **建连鉴权与媒体分轨**：每次 [connect] 先向千问 AI 平台 `/api/v1/webrtc/realtime` 申请一次性 `moq` 建连凭证，
 *    再经 [QwenAoqTransport] 获取进程级单例 `AoqClientEngine` 租约（优先级 `REALTIME`）。
 * 2. **外部音频 I/O + 服务端语义判轮**：
 *    - 上行：建连时关闭 Audio 媒体轨发送；收到 `session.updated` 确认后依次冲刷历史上下文、开启 Audio 轨发送，
 *      并将应用侧消回声后的 16 kHz 单声道 PCM16 推入 `pushExternalPcm16`（SDK 编码为 Opus 经 QUIC 传输）。
 *    - 判轮：`Qwen-Omni-Realtime` 启用 `semantic_vad`，`Qwen-Audio-Realtime` 启用 `smart_turn_v2`，
 *      服务端自动识别轮次边界并下发 `input_audio_buffer.committed` 与 `response.created`。
 *    - 下行：SDK 解码 Opus 为 24 kHz 单声道 PCM16，经 `AoqTransportEvent.DownlinkAudio` 送入应用播放器。
 * 3. **双端打断与播放缓冲秒清**：无论是本地近端 VAD 先检测到用户开口（[cancelResponse]），
 *    还是服务端先下发 `input_audio_buffer.speech_started`，均立即调用 [QwenAoqSession.interruptPlayout]
 *    清空 SDK 内部播放缓冲并进入静默窗口，直到下一个 `response.created` 才恢复放行下行音频。
 * 4. **通话内手动输入（[RealtimeManualInputSink]）**：
 *    - 文本消息在全系千问 Realtime 模型上均支持（`conversation.item.create` + `response.create`）。
 *    - 图片 + 文字在 `Qwen-Omni-Realtime` 模型上通过 Data 轨 `input_image_buffer.append` 发送（自动缩放压缩为
 *      `<= 1080p` 且 `<= 190 KB` 的 JPEG，若当前轮尚未上行过音频帧则先补一帧静音保底再随 `commit` 提交）。
 */
internal class QwenRealtimeModel(
    private val endpoint: String,
    private val model: String,
    private val apiKey: String,
    /** 会话音色；会话首个 `session.update` 下发，测试据此断言音色解析结果。 */
    internal val voice: String,
    /** 千问子业务空间 ID（含 `token-plan`）；已体现在 `endpoint` 域名中，并透传给凭证分配请求。 */
    private val workspaceId: String?,
    private val ticketClient: QwenAoqTicketClient,
    private val aoqTransport: QwenAoqTransport,
) : Model {
    override val name: String = "qwen-realtime:$model"

    override fun generateContent(request: LlmRequest, stream: Boolean): Flow<LlmResponse> =
        flow { throw UnsupportedOperationException("Realtime 模型不提供非实时文本调用") }

    override suspend fun connect(request: LlmRequest): LiveConnection {
        val instructions = request.config.systemInstruction?.parts.orEmpty()
            .filter { it.text != null }
            .joinToString("") { it.text.orEmpty() }
        val tools = request.config.tools.orEmpty().flatMap { it.functionDeclarations.orEmpty() }
        val ticket = ticketClient.allocate(
            baseUrl = endpoint,
            model = model,
            apiKey = apiKey,
            workspaceId = workspaceId,
        )
        val session = aoqTransport.openSession(ticket, AoqSessionSpec.Realtime)
        return Connection(session, instructions, tools)
    }

    private inner class Connection(
        private val session: QwenAoqSession,
        private val instructions: String,
        private val toolDeclarations: List<FunctionDeclaration>,
    ) : LiveConnection,
        RealtimeInstructionSink,
        RealtimeFunctionCallSink,
        RealtimeTurnControlSink,
        RealtimeManualInputSink {

        private val collecting = Mutex()

        /** 串行化音频、提交、取消、手动输入与响应创建，避免协程间发送顺序交叉。 */
        private val sendMutex = Mutex()

        /** 仅在同一次 AOQ 会话的 `session.updated` 后完成。 */
        private val sessionReady = CompletableDeferred<Unit>()

        @Volatile
        private var responseActive = false

        /** 已发出 `response.create`、但尚未收到 `response.created`。 */
        @Volatile
        private var responseRequested = false

        /** 请求确认前发生打断；`response.created` 到达时必须补发取消。 */
        @Volatile
        private var cancelPending = false

        /** 手动输入的 `response.create` 已发出，旧响应取消后的 `response.done` 不得抹掉本次请求状态。 */
        @Volatile
        private var manualResponseRequested = false

        /** `session.updated` 确认前的上行缓冲；满则丢最旧，确认后一次冲出。 */
        private val pendingAudio = ArrayDeque<ByteArray>()
        private var pendingAudioBytes = 0

        /** `session.updated` 确认前的历史消息缓冲；确认后在开启音频上行前一次冲出。 */
        private val pendingHistory = mutableListOf<JsonObject>()

        @Volatile
        private var sessionConfigured = false

        /** 当前轮是否至少上行过一帧音频（Omni `input_image_buffer.append` 的前置条件）。 */
        @Volatile
        private var hasPushedAudioInTurn = false

        /** 静默窗口：用户打断后置位，丢弃残余下行音频与转写增量直到下一个 `response.created`。 */
        @Volatile
        private var suppressAudio = false

        /** 本条响应内是否出现过助手转写增量；`transcript.done` 防重复用。 */
        @Volatile
        private var sawTranscriptDelta = false

        /** 服务端 `function_call` 参数累积；仅接收循环访问。 */
        private val toolCalls = RealtimeToolCallBuffer()

        override val manualInputReady: Boolean
            get() = sessionConfigured

        override suspend fun updateInstructions(instructions: String) {
            check(sessionConfigured)
            sendMutex.withLock {
                session.sendData(QwenRealtimeProtocol.instructionsUpdate(instructions))
            }
        }

        override suspend fun commitAudioTurn() {
            sessionReady.await()
            sendMutex.withLock {
                for (event in QwenRealtimeProtocol.commitAudioTurn()) {
                    session.sendData(event)
                }
                hasPushedAudioInTurn = false
                responseRequested = true
            }
        }

        override suspend fun cancelResponse() {
            sendMutex.withLock {
                // 无论服务端响应是否已进入 active，本地开口即刻排空 SDK 播放缓冲。
                cancellationAwareRunCatching { session.interruptPlayout() }
                when {
                    responseActive -> {
                        responseActive = false
                        responseRequested = false
                        suppressAudio = true
                        cancellationAwareRunCatching { session.sendData(QwenRealtimeProtocol.cancelResponse()) }
                            .onFailure { Log.w(TAG, "取消本地打断响应失败（连接可能已断开）", it) }
                    }
                    responseRequested -> {
                        responseRequested = false
                        cancelPending = true
                        suppressAudio = true
                    }
                }
            }
        }

        override suspend fun submitUserContent(content: Content) {
            check(sessionConfigured)
            val imageBlobs = content.parts.mapNotNull { part ->
                part.inlineData?.takeIf { it.data != null && it.data!!.isNotEmpty() }
            }
            val textParts = content.parts.filter { it.thought != true && !it.text.isNullOrBlank() }
            if (imageBlobs.isNotEmpty() && !QwenRealtimeVoices.isOmniRealtimeModel(model)) {
                throw UnsupportedOperationException("当前 Qwen-Audio-Realtime 模型不支持发送图片，请切换至 Qwen-Omni-Realtime 模型")
            }
            require(imageBlobs.isNotEmpty() || textParts.isNotEmpty()) { "手动提交内容不能为空" }

            val encodedImages = if (imageBlobs.isEmpty()) {
                emptyList()
            } else {
                withContext(Dispatchers.IO) {
                    imageBlobs.map { blob ->
                        QwenRealtimeImageTranscoder.encodeJpegBase64(
                            rawBytes = checkNotNull(blob.data),
                            mimeType = blob.mimeType,
                        )
                    }
                }
            }

            val messageItem = if (textParts.isNotEmpty()) {
                QwenRealtimeProtocol.createMessageItem(
                    content = Content(role = Role.USER, parts = textParts),
                    itemId = "manual_" + UUID.randomUUID().toString().replace("-", "").take(24),
                )
            } else {
                null
            }

            sendMutex.withLock {
                // 若上一轮正在播报或生成，先打断并排空本地/SDK 播放缓冲。
                cancellationAwareRunCatching { session.interruptPlayout() }
                if (responseActive || responseRequested) {
                    val awaitingCreated = responseRequested
                    responseActive = false
                    responseRequested = false
                    suppressAudio = true
                    if (awaitingCreated) {
                        cancelPending = true
                    } else {
                        cancellationAwareRunCatching { session.sendData(QwenRealtimeProtocol.cancelResponse()) }
                            .onFailure { Log.w(TAG, "取消手动输入前的响应失败", it) }
                    }
                }

                if (encodedImages.isNotEmpty()) {
                    // 官方约束：发送 input_image_buffer.append 前本轮至少要有过音频输入；
                    // 随后通过 input_audio_buffer.commit 将图像缓冲区一并提交进上下文。
                    if (!hasPushedAudioInTurn) {
                        val silence20ms = ByteArray(SILENCE_PRIMER_BYTES_16K)
                        session.pushExternalPcm16(silence20ms)
                        session.sendData(QwenRealtimeProtocol.appendAudio(silence20ms))
                        hasPushedAudioInTurn = true
                    }
                    for (base64Jpeg in encodedImages) {
                        session.sendData(QwenRealtimeProtocol.appendImage(base64Jpeg))
                    }
                    session.sendData(QwenRealtimeProtocol.commitAudioBuffer())
                    hasPushedAudioInTurn = false
                }

                if (messageItem != null) {
                    session.sendData(messageItem)
                }

                session.sendData(QwenRealtimeProtocol.createResponse())
                responseRequested = true
                manualResponseRequested = true
            }
        }

        override suspend fun sendHistory(history: List<Content>) {
            val events = QwenRealtimeProtocol.historyMessages(history)
            if (events.isEmpty()) return
            sendMutex.withLock {
                if (!sessionConfigured) {
                    pendingHistory.addAll(events)
                } else {
                    for (event in events) {
                        session.sendData(event)
                    }
                }
            }
        }

        override suspend fun sendContent(content: Content, partial: Boolean) {
            throw UnsupportedOperationException("Realtime 全双工会话不接受非流式 sendContent；手动输入请走 submitUserContent")
        }

        override suspend fun sendRealtime(input: RealtimeInput) {
            when (input) {
                is RealtimeInput.Audio -> {
                    require(input.blob.mimeType == "audio/pcm;rate=16000") { "Expected mono PCM16 at 16 kHz" }
                    val bytes = input.blob.data ?: return
                    sendMutex.withLock {
                        if (!sessionConfigured) {
                            bufferAudio(bytes)
                        } else {
                            sendAudio(bytes)
                        }
                    }
                }
                RealtimeInput.ActivityStart, RealtimeInput.ActivityEnd, RealtimeInput.AudioStreamEnd -> Unit
                is RealtimeInput.Video -> throw UnsupportedOperationException("Realtime 会话暂未开启连续视频轨推流")
            }
        }

        override fun receive(): Flow<LlmResponse> = flow {
            check(collecting.tryLock()) { "Only one live receiver is allowed" }
            try {
                val events = session.events()
                while (true) {
                    val transportEvent = events.receiveCatching().getOrNull() ?: break
                    when (transportEvent) {
                        AoqTransportEvent.Connected -> {
                            Log.i(TAG, "Qwen AOQ 已连接，下发 session.update (model=$model, tools=${toolDeclarations.size})")
                            sendMutex.withLock {
                                session.sendData(
                                    QwenRealtimeProtocol.sessionUpdate(
                                        instructions = instructions,
                                        voice = voice,
                                        tools = toolDeclarations,
                                        modelId = model,
                                    ),
                                )
                            }
                        }
                        is AoqTransportEvent.DownlinkAudio -> {
                            if (!suppressAudio && transportEvent.pcm16.isNotEmpty()) {
                                emit(audioResponse(transportEvent.pcm16))
                            }
                        }
                        is AoqTransportEvent.DataMessage -> {
                            when (val event = QwenRealtimeProtocol.parse(transportEvent.payload)) {
                                QwenRealtimeEvent.SessionUpdated -> sendMutex.withLock {
                                    sessionConfigured = true
                                    flushPendingHistory()
                                    session.setAudioSendEnabled(true)
                                    flushPendingAudio()
                                    sessionReady.complete(Unit)
                                }
                                QwenRealtimeEvent.ResponseCreated -> sendMutex.withLock {
                                    responseActive = !cancelPending
                                    sawTranscriptDelta = false
                                    if (cancelPending) {
                                        cancelPending = false
                                        suppressAudio = true
                                        cancellationAwareRunCatching { session.interruptPlayout() }
                                        cancellationAwareRunCatching {
                                            session.sendData(QwenRealtimeProtocol.cancelResponse())
                                        }.onFailure { Log.w(TAG, "取消延迟确认的响应失败", it) }
                                    } else {
                                        responseRequested = false
                                        manualResponseRequested = false
                                        suppressAudio = false
                                    }
                                }
                                QwenRealtimeEvent.SpeechStarted -> {
                                    // 服务端语义判轮检测到用户有效开口：清空 SDK 播放缓冲并通知编排层立即停播。
                                    suppressAudio = true
                                    sendMutex.withLock {
                                        responseActive = false
                                        cancellationAwareRunCatching { session.interruptPlayout() }
                                    }
                                    toolCalls.discardUnfinished()
                                    emit(LlmResponse(interrupted = true))
                                }
                                is QwenRealtimeEvent.SpeechStopped -> {
                                    if (event.turnInvalid) {
                                        Log.d(TAG, "smart_turn_v2 判定当前片段为无效轮 (itemId=${event.itemId})，忽略提交")
                                    }
                                }
                                is QwenRealtimeEvent.AudioDelta -> {
                                    if (!suppressAudio && event.pcm24k.isNotEmpty()) {
                                        emit(audioResponse(event.pcm24k))
                                    }
                                }
                                is QwenRealtimeEvent.AssistantTranscriptDelta -> {
                                    if (!suppressAudio && event.text.isNotEmpty()) {
                                        sawTranscriptDelta = true
                                        emit(
                                            LlmResponse(
                                                outputTranscription = Transcription(text = event.text, finished = false),
                                                partial = true,
                                            ),
                                        )
                                    }
                                }
                                is QwenRealtimeEvent.AssistantTranscriptDone -> {
                                    if (!suppressAudio && !sawTranscriptDelta && event.transcript.isNotEmpty()) {
                                        emit(
                                            LlmResponse(
                                                outputTranscription = Transcription(text = event.transcript, finished = false),
                                                partial = true,
                                            ),
                                        )
                                    }
                                }
                                is QwenRealtimeEvent.UserTranscriptDelta -> {
                                    if (event.text.isNotEmpty()) {
                                        emit(
                                            LlmResponse(
                                                inputTranscription = Transcription(text = event.text, finished = false),
                                            ),
                                        )
                                    }
                                }
                                is QwenRealtimeEvent.UserTranscript -> {
                                    emit(
                                        LlmResponse(
                                            inputTranscription = Transcription(text = event.transcript, finished = true),
                                        ),
                                    )
                                }
                                is QwenRealtimeEvent.TurnCommitted -> {
                                    hasPushedAudioInTurn = false
                                    emit(LlmResponse(customMetadata = mapOf(VoiceAudioMarkers.TURN_COMMITTED to true)))
                                }
                                is QwenRealtimeEvent.ToolCallStarted -> toolCalls.onStarted(event.callId, event.name)
                                is QwenRealtimeEvent.ToolCallArgumentsDelta -> toolCalls.onDelta(event.callId, event.delta)
                                is QwenRealtimeEvent.ToolCallArgumentsDone ->
                                    toolCalls.onDone(event.callId, event.arguments)
                                        ?.takeUnless { suppressAudio }
                                        ?.let { emit(functionCallResponse(it)) }
                                is QwenRealtimeEvent.ResponseDone -> {
                                    val disposition = realtimeResponseDisposition(event.status)
                                    sendMutex.withLock {
                                        responseActive = false
                                        responseRequested = responseRequested && manualResponseRequested
                                        suppressAudio = suppressAudio || disposition == RealtimeResponseDisposition.DISCARD
                                    }
                                    if (suppressAudio) {
                                        toolCalls.discardUnfinished()
                                    } else {
                                        when (disposition) {
                                            RealtimeResponseDisposition.DISCARD -> toolCalls.discardUnfinished()
                                            RealtimeResponseDisposition.UNKNOWN -> {
                                                Log.w(TAG, "未知的 response.done 状态，按完成处理: ${event.status}")
                                                for (call in toolCalls.flushUnfinished()) emit(functionCallResponse(call))
                                            }
                                            RealtimeResponseDisposition.FLUSH ->
                                                for (call in toolCalls.flushUnfinished()) emit(functionCallResponse(call))
                                        }
                                    }
                                    emit(LlmResponse(turnComplete = true))
                                }
                                is QwenRealtimeEvent.ProtocolError -> {
                                    // 并发打断下 response.cancel 若恰逢服务端刚结束响应会报无活动响应错误，仅记日志不炸断整通通话。
                                    if (isBenignCancelRaceError(event)) {
                                        Log.d(TAG, "忽略打断竞态下的服务端提示: ${event.code} / ${event.message}")
                                    } else {
                                        emit(
                                            LlmResponse(
                                                errorCode = event.code,
                                                errorMessage = event.message,
                                            ),
                                        )
                                    }
                                }
                                QwenRealtimeEvent.Ignored -> Unit
                            }
                        }
                        is AoqTransportEvent.Failure -> {
                            sessionReady.completeExceptionally(transportEvent.error)
                            throw transportEvent.error
                        }
                        AoqTransportEvent.Closed -> {
                            sessionReady.completeExceptionally(IllegalStateException("千问 AOQ Realtime 会话在配置确认前关闭"))
                            break
                        }
                    }
                }
            } finally {
                sessionReady.completeExceptionally(IllegalStateException("千问 AOQ Realtime 接收循环已结束"))
                collecting.unlock()
            }
        }

        override suspend fun closeSession() {
            sessionReady.completeExceptionally(IllegalStateException("千问 AOQ Realtime 会话已关闭"))
            session.close()
        }

        private fun bufferAudio(bytes: ByteArray) {
            pendingAudio.addLast(bytes)
            pendingAudioBytes += bytes.size
            while (pendingAudioBytes > MAX_PENDING_AUDIO_BYTES) {
                pendingAudio.removeFirstOrNull()?.let { pendingAudioBytes -= it.size }
            }
        }

        private suspend fun flushPendingHistory() {
            val buffered = pendingHistory.toList()
            pendingHistory.clear()
            for (event in buffered) {
                session.sendData(event)
            }
        }

        private suspend fun flushPendingAudio() {
            val buffered = pendingAudio.toList()
            pendingAudio.clear()
            pendingAudioBytes = 0
            buffered.forEach { sendAudio(it) }
        }

        private suspend fun sendAudio(bytes: ByteArray) {
            hasPushedAudioInTurn = true
            session.pushExternalPcm16(bytes)
        }

        private fun audioResponse(pcm24k: ByteArray): LlmResponse = LlmResponse(
            content = Content(
                role = Role.MODEL,
                parts = listOf(
                    Part(
                        inlineData = Blob(
                            mimeType = "audio/pcm;rate=24000",
                            data = pcm24k,
                        ),
                    ),
                ),
            ),
            partial = true,
        )

        private fun functionCallResponse(call: RealtimeToolCallBuffer.CompletedCall): LlmResponse = LlmResponse(
            content = Content(
                role = Role.MODEL,
                parts = listOf(
                    Part(
                        functionCall = FunctionCall(
                            name = call.name,
                            args = parseFunctionArguments(call.arguments),
                            id = call.callId,
                        ),
                    ),
                ),
            ),
        )

        private fun isBenignCancelRaceError(error: QwenRealtimeEvent.ProtocolError): Boolean {
            val msg = error.message.lowercase()
            return "cancel" in msg && ("no active response" in msg || "not in progress" in msg || "cannot cancel" in msg)
        }

        override suspend fun sendFunctionResult(callId: String, outputJson: String) {
            sendMutex.withLock {
                cancellationAwareRunCatching { session.sendData(QwenRealtimeProtocol.functionCallOutput(callId, outputJson)) }
                    .onFailure { Log.w(TAG, "写回工具结果失败（连接可能已断开）", it) }
            }
        }

        override suspend fun sendResponseTrigger() {
            sendMutex.withLock {
                cancellationAwareRunCatching { session.sendData(QwenRealtimeProtocol.createResponse()) }
                    .onFailure { Log.w(TAG, "触发工具二轮响应失败（连接可能已断开）", it) }
                    .onSuccess { responseRequested = true }
            }
        }
    }

    private companion object {
        const val TAG = "QwenRealtimeModel"

        /** 配置确认前的上行缓冲上限；约 8 秒 16 kHz PCM16，超出丢最旧。 */
        const val MAX_PENDING_AUDIO_BYTES = 256 * 1024

        /** 20ms 的 16 kHz 单声道 16-bit 全零静音帧（640 字节），供纯图文手动提交补足音频前置条件。 */
        const val SILENCE_PRIMER_BYTES_16K = 640
    }
}
