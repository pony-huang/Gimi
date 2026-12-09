package github.ponyhuang.gimi.data.modelaccess.qwen.aoq

import android.content.Context
import android.util.Log
import com.alibaba.aoq.clientsdk.AoqClientEngine
import com.alibaba.aoq.clientsdk.AoqClientListener
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dagger.hilt.android.qualifiers.ApplicationContext
import github.ponyhuang.gimi.core.storage.AppDirectoryResolver
import github.ponyhuang.gimi.data.modelaccess.ModelAccessStorage
import github.ponyhuang.gimi.domain.voice.repository.VoiceNetworkException
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * AOQ 原生引擎驱动句柄，将 `AoqClientEngine` 的静态 JNI 调用隔离在薄适配层后，
 * 便于在 JVM 单元测试中直接验证 [AndroidAoqEngineCoordinator] 的租约互斥与优先级抢占逻辑。
 */
internal interface AoqEngineDriver {
    fun start(
        ticket: QwenAoqConnectTicket,
        spec: AoqSessionSpec,
        workDir: File,
        onEvent: (AoqTransportEvent) -> Unit,
        onConnected: () -> Unit,
    )

    fun addExternalUplinkStream(sampleRateHz: Int): Boolean
    fun sendData(jsonBytes: ByteArray): Int
    fun setAudioSendEnabled(enabled: Boolean): Int
    fun pushExternalPcm16(pcm16: ByteArray, sampleRateHz: Int): Int
    fun interruptPlayout()
    fun shutdown(spec: AoqSessionSpec)
}

/**
 * 生产环境基于 `AoqClientEngine`（v1.4.2）的进程级单例引擎协调器。
 *
 * 关键不变量：
 * 1. `AoqClientEngine` 在底层 C++ 层为进程级静态单例，并发 `createEngine` 会发生状态踩踏；
 *    所有会话必须经本协调器串行持有租约，关闭时执行完整 `disconnect()` + `AoqClientEngine.destroy()`。
 * 2. 当用户主动发起实时通话（[AoqLeasePriority.REALTIME]）或语音听写（[AoqLeasePriority.RECOGNITION]），
 *    而当前租约被低优先级的后台合成（[AoqLeasePriority.SYNTHESIS]）占用时，协调器主动抢占并等待旧引擎销毁，
 *    避免聊天朗读阻塞通话建连。
 * 3. 采集与播放统一以 `isExternal = true` 运行，严禁 SDK 内部 `AliRtcAudioManager` 接管系统音频焦点、
 *    `MODE_IN_COMMUNICATION` 或蓝牙 SCO 路由（统一由应用的 `VoiceAudioRecorder` 与 `VoiceAudioRoutingController` 独占）。
 */
@Singleton
class AndroidAoqEngineCoordinator internal constructor(
    private val workDirProvider: () -> File,
    private val driverFactory: () -> AoqEngineDriver,
) : QwenAoqTransport {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        directoryResolver: AppDirectoryResolver,
    ) : this(
        workDirProvider = { directoryResolver.resolve(ModelAccessStorage.AoqSdkWorkDir, create = true) },
        driverFactory = { NativeAoqEngineDriver(context.applicationContext) },
    )

    private val engineMutex = Mutex()
    private val stateLock = Any()
    private var activeHolder: ActiveHolder? = null

    /**
     * 当前持有 AOQ 全局单例引擎租约的会话记录。
     *
     * @property priority 持有者的租约优先级。
     * @property preempt 请求持有者立即终止并释放底层引擎的回调。
     * @property released 底层引擎完成 `destroy()` 并释放 `engineMutex` 后完成的信号。
     */
    private data class ActiveHolder(
        val priority: AoqLeasePriority,
        val preempt: () -> Unit,
        val released: CompletableDeferred<Unit>,
    )

    override suspend fun openSession(
        ticket: QwenAoqConnectTicket,
        spec: AoqSessionSpec,
    ): QwenAoqSession {
        // 若当前存在更低优先级的后台合成租约，先触发抢占并等待其释放，再进入 engineMutex 竞争。
        val preemptTarget = synchronized(stateLock) {
            activeHolder?.takeIf { spec.priority.level > it.priority.level }
        }
        if (preemptTarget != null) {
            Log.i(TAG, "高优先级 AOQ 会话 (${spec.priority}) 抢占当前租约 (${preemptTarget.priority})")
            preemptTarget.preempt()
            preemptTarget.released.await()
        }

        engineMutex.lock()
        val released = CompletableDeferred<Unit>()
        return try {
            val driver = driverFactory()
            val session = ManagedAoqSession(
                ticket = ticket,
                spec = spec,
                workDir = workDirProvider(),
                driver = driver,
                onRelease = {
                    synchronized(stateLock) {
                        if (activeHolder?.released === released) {
                            activeHolder = null
                        }
                    }
                    try {
                        engineMutex.unlock()
                    } finally {
                        released.complete(Unit)
                    }
                },
            )
            synchronized(stateLock) {
                activeHolder = ActiveHolder(
                    priority = spec.priority,
                    preempt = { session.preempt() },
                    released = released,
                )
            }
            session.start()
            session
        } catch (error: Throwable) {
            synchronized(stateLock) {
                if (activeHolder?.released === released) {
                    activeHolder = null
                }
            }
            try {
                engineMutex.unlock()
            } finally {
                released.complete(Unit)
            }
            throw error
        }
    }

    private class ManagedAoqSession(
        private val ticket: QwenAoqConnectTicket,
        private val spec: AoqSessionSpec,
        private val workDir: File,
        private val driver: AoqEngineDriver,
        private val onRelease: () -> Unit,
    ) : QwenAoqSession {
        private val channel = Channel<AoqTransportEvent>(Channel.UNLIMITED)
        private val closed = AtomicBoolean(false)
        private val externalStreamReady = AtomicBoolean(false)
        private val opMutex = Mutex()

        fun start() {
            driver.start(
                ticket = ticket,
                spec = spec,
                workDir = workDir,
                onEvent = { event ->
                    if (!closed.get()) {
                        channel.trySend(event)
                        if (event is AoqTransportEvent.Failure || event is AoqTransportEvent.Closed) {
                            channel.close()
                        }
                    }
                },
                onConnected = {
                    if (!closed.get() && spec.uplinkMode == AoqUplinkMode.EXTERNAL_OPUS_16K) {
                        if (driver.addExternalUplinkStream(spec.uplinkSampleRateHz)) {
                            externalStreamReady.set(true)
                        } else {
                            channel.trySend(
                                AoqTransportEvent.Failure(IOException("注册 AOQ 外部音频上行流失败")),
                            )
                        }
                    }
                },
            )
        }

        fun preempt() {
            if (!closed.get()) {
                channel.trySend(
                    AoqTransportEvent.Failure(IOException("AOQ 引擎租约已被更高优先级语音任务抢占")),
                )
                channel.close()
            }
        }

        override fun events(): ReceiveChannel<AoqTransportEvent> = channel

        override suspend fun sendData(payload: JsonObject) {
            val bytes = payload.toString().toByteArray(StandardCharsets.UTF_8)
            opMutex.withLock {
                if (closed.get()) throw IOException("AOQ 会话已关闭")
                val ret = driver.sendData(bytes)
                if (ret != 0) {
                    throw IOException("AOQ sendDataMsg 失败（code=$ret）")
                }
            }
        }

        override suspend fun setAudioSendEnabled(enabled: Boolean) {
            opMutex.withLock {
                if (closed.get()) return
                val ret = driver.setAudioSendEnabled(enabled)
                if (ret != 0) {
                    Log.w(TAG, "AOQ enableSendMediaStream(Audio, $enabled) 返回非零: $ret")
                }
            }
        }

        override suspend fun pushExternalPcm16(pcm16: ByteArray) {
            if (pcm16.isEmpty() || spec.uplinkMode != AoqUplinkMode.EXTERNAL_OPUS_16K) return
            var attempts = 0
            while (!closed.get() && externalStreamReady.get()) {
                val ret = opMutex.withLock {
                    if (closed.get() || !externalStreamReady.get()) return
                    driver.pushExternalPcm16(pcm16, spec.uplinkSampleRateHz)
                }
                if (ret != AOQ_BUFFER_FULL_CODE) {
                    if (ret != 0) {
                        Log.w(TAG, "AOQ pushAudioExternalStreamData 返回非零: $ret")
                    }
                    return
                }
                attempts += 1
                if (attempts >= MAX_BUFFER_FULL_RETRIES) {
                    Log.w(TAG, "AOQ 外部上行缓冲持续满载，丢弃一帧音频防止采集积压")
                    return
                }
                delay(BUFFER_FULL_BACKOFF_MS)
            }
        }

        override suspend fun interruptPlayout() {
            opMutex.withLock {
                if (!closed.get()) {
                    driver.interruptPlayout()
                }
            }
        }

        override suspend fun close() {
            if (!closed.compareAndSet(false, true)) return
            externalStreamReady.set(false)
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    opMutex.withLock {
                        runCatching { driver.shutdown(spec) }
                            .onFailure { Log.w(TAG, "关闭 AOQ 原生引擎时出现异常", it) }
                    }
                } finally {
                    channel.close()
                    onRelease()
                }
            }
        }
    }

    private class NativeAoqEngineDriver(
        private val appContext: Context,
    ) : AoqEngineDriver {
        @Volatile
        private var engine: AoqClientEngine? = null

        @Volatile
        private var activeStreamId: String? = null

        override fun start(
            ticket: QwenAoqConnectTicket,
            spec: AoqSessionSpec,
            workDir: File,
            onEvent: (AoqTransportEvent) -> Unit,
            onConnected: () -> Unit,
        ) {
            val createConfig = AoqClientEngine.AoqCreateConfig().apply {
                this.workDir = workDir.absolutePath
                this.isBTScoMode = false
                this.pauseByOtherAppCall = false
                this.enableDumpAudio = false
            }
            val listener = object : AoqClientListener() {
                override fun onConnectionStatusChange(status: AoqClientEngine.AoqConnectionStatus) {
                    when (status) {
                        AoqClientEngine.AoqConnectionStatus.AoqConnectionStatusConnected -> {
                            onConnected()
                            onEvent(AoqTransportEvent.Connected)
                        }
                        AoqClientEngine.AoqConnectionStatus.AoqConnectionStatusFailed -> {
                            onEvent(
                                AoqTransportEvent.Failure(
                                    VoiceNetworkException("千问 AOQ 传输连接失败"),
                                ),
                            )
                        }
                        AoqClientEngine.AoqConnectionStatus.AoqConnectionStatusDisconnected -> {
                            onEvent(AoqTransportEvent.Closed)
                        }
                        else -> Unit
                    }
                }

                override fun onDataMsg(msg: AoqClientEngine.AoqDataMsg) {
                    val bytes = msg.data ?: return
                    if (bytes.isEmpty()) return
                    val text = String(bytes, StandardCharsets.UTF_8)
                    val parsed = runCatching { JsonParser.parseString(text) as? JsonObject }.getOrNull()
                    if (parsed != null) {
                        onEvent(AoqTransportEvent.DataMessage(parsed))
                    } else {
                        Log.w(TAG, "忽略非 JSON 的 AOQ Data 轨消息")
                    }
                }

                override fun onError(code: Int, message: String?) {
                    Log.e(TAG, "AOQ SDK onError: code=$code, message=$message")
                    onEvent(
                        AoqTransportEvent.Failure(
                            VoiceNetworkException("千问 AOQ 引擎错误（code=$code）"),
                        ),
                    )
                }

                override fun onWarning(code: Int, message: String?) {
                    Log.w(TAG, "AOQ SDK onWarning: code=$code, message=$message")
                }
            }

            val created = AoqClientEngine.createEngine(appContext, createConfig, listener)
                ?: throw IOException("创建 AoqClientEngine 失败")
            engine = created

            configureDownlink(created, spec, onEvent)
            configureUplink(created, spec)

            val connectConfig = buildConnectConfig(ticket, spec)
            val ret = created.connect(connectConfig)
            if (ret != 0) {
                runCatching { AoqClientEngine.destroy() }
                engine = null
                throw VoiceNetworkException("发起千问 AOQ 连接失败（code=$ret）")
            }
        }

        private fun configureUplink(
            engine: AoqClientEngine,
            spec: AoqSessionSpec,
        ) {
            when (spec.uplinkMode) {
                AoqUplinkMode.NONE -> Unit
                AoqUplinkMode.DATA_CHANNEL_ONLY -> {
                    // ASR 官方方案：声明发布 Audio 轨，但在建连前关闭音频媒体上行，通过 Data 轨推流。
                    engine.enableSendMediaStream(AoqClientEngine.AoqTrackType.AoqTrackTypeAudio, false)
                }
                AoqUplinkMode.EXTERNAL_OPUS_16K -> {
                    val encoderConfig = AoqClientEngine.AoqAudioCodecConfig().apply {
                        trackType = AoqClientEngine.AoqTrackType.AoqTrackTypeAudio
                        codecType = AoqClientEngine.AoqEncoderType.AoqEncoderTypeAudioOpus
                        sampleRate = spec.uplinkSampleRateHz
                        channel = 1
                    }
                    engine.setAudioEncoderConfig(encoderConfig)
                    val captureConfig = AoqClientEngine.AoqAudioCaptureConfig().apply {
                        isExternal = true
                        isVoipMode = false
                        channel = 1
                    }
                    engine.startAudioCapture(captureConfig)
                    // 严格遵循官方时序：session.updated 确认前禁止上行媒体帧。
                    engine.enableSendMediaStream(AoqClientEngine.AoqTrackType.AoqTrackTypeAudio, false)
                }
            }
        }

        private fun configureDownlink(
            engine: AoqClientEngine,
            spec: AoqSessionSpec,
            onEvent: (AoqTransportEvent) -> Unit,
        ) {
            when (spec.downlinkMode) {
                AoqDownlinkMode.NONE -> Unit
                AoqDownlinkMode.PLAYBACK_OPUS_24K -> {
                    val decoderConfig = AoqClientEngine.AoqAudioCodecConfig().apply {
                        trackType = AoqClientEngine.AoqTrackType.AoqTrackTypeAudio
                        codecType = AoqClientEngine.AoqEncoderType.AoqEncoderTypeAudioOpus
                        sampleRate = spec.downlinkSampleRateHz
                        channel = 1
                    }
                    engine.setAudioDecoderConfig(decoderConfig)
                    engine.setAudioFrameObserver(
                        object : AoqClientListener.AoqAudioFrameListener {
                            override fun onPlaybackAudioFrame(frame: AoqClientEngine.AoqAudioFrameData) {
                                val data = frame.dataPtr ?: return
                                val size = frame.dataSize
                                if (size <= 0) return
                                val safeSize = minOf(size, data.size)
                                // 回调缓冲区仅在回调期间有效，立即深拷贝再投递给协程通道。
                                onEvent(AoqTransportEvent.DownlinkAudio(data.copyOf(safeSize)))
                            }
                        },
                    )
                    val observerConfig = AoqClientEngine.AoqAudioObserverConfig().apply {
                        sampleRate = spec.downlinkSampleRateHz
                        channels = 1
                        mode = AoqClientEngine.AoqAudioObserverMode.AoqAudioObserverModeReadOnly
                    }
                    engine.enableAudioFrameObserver(
                        true,
                        AoqClientEngine.AoqAudioSource.AoqAudioSourcePlayback,
                        observerConfig,
                    )
                    val playbackConfig = AoqClientEngine.AoqAudioPlaybackConfig().apply {
                        isExternal = true
                        isVoipMode = false
                        channel = 1
                    }
                    engine.startAudioPlayer(playbackConfig)
                }
                AoqDownlinkMode.RECEIVED_PCM_SEGMENT_24K -> {
                    // 官方 v1.4.2 TTS 方案：在 connect() 前注册 AoqAudioSourceReceived + 外部播放 + PCM Segment。
                    engine.setAudioFrameObserver(
                        object : AoqClientListener.AoqAudioFrameListener {
                            override fun onReceivedAudioFrame(
                                trackType: AoqClientEngine.AoqTrackType,
                                frame: AoqClientEngine.AoqAudioFrameData,
                            ) {
                                if (trackType != AoqClientEngine.AoqTrackType.AoqTrackTypeAudio) return
                                val data = frame.dataPtr ?: return
                                val size = frame.dataSize
                                if (size <= 0) return
                                val safeSize = minOf(size, data.size)
                                onEvent(AoqTransportEvent.DownlinkAudio(data.copyOf(safeSize)))
                            }
                        },
                    )
                    val observerConfig = AoqClientEngine.AoqAudioObserverConfig().apply {
                        sampleRate = spec.downlinkSampleRateHz
                        channels = 1
                        mode = AoqClientEngine.AoqAudioObserverMode.AoqAudioObserverModeReadOnly
                    }
                    engine.enableAudioFrameObserver(
                        true,
                        AoqClientEngine.AoqAudioSource.AoqAudioSourceReceived,
                        observerConfig,
                    )
                    val playbackConfig = AoqClientEngine.AoqAudioPlaybackConfig().apply {
                        isExternal = true
                        isVoipMode = false
                        channel = 1
                    }
                    engine.startAudioPlayer(playbackConfig)
                    val decoderConfig = AoqClientEngine.AoqAudioCodecConfig().apply {
                        trackType = AoqClientEngine.AoqTrackType.AoqTrackTypeAudio
                        codecType = AoqClientEngine.AoqEncoderType.AoqEncoderTypeAudioPCM
                        sampleRate = spec.downlinkSampleRateHz
                        channel = 1
                    }
                    engine.setAudioDecoderConfig(decoderConfig)
                }
            }
        }

        private fun buildConnectConfig(
            ticket: QwenAoqConnectTicket,
            spec: AoqSessionSpec,
        ): AoqClientEngine.AoqConnectConfig = AoqClientEngine.AoqConnectConfig().apply {
            token = ticket.token
            sid = ticket.sid
            certFingerprint = ticket.certFingerprint
            workspaceIdHash = ticket.workspaceIdHash
            relayEndpoints = ticket.relayEndpoints.map { ep ->
                AoqClientEngine.AoqRelayEndpoint().apply {
                    routeIndex = ep.routeIndex
                    endpoint = ep.endpoint
                    port = ep.port
                    tcpPort = ep.tcpPort
                }
            }
            publishTracks = buildList {
                if (spec.uplinkMode != AoqUplinkMode.NONE) {
                    add(
                        AoqClientEngine.AoqTrackParam().apply {
                            trackType = AoqClientEngine.AoqTrackType.AoqTrackTypeAudio
                        },
                    )
                }
                add(
                    AoqClientEngine.AoqTrackParam().apply {
                        trackType = AoqClientEngine.AoqTrackType.AoqTrackTypeData
                    },
                )
            }
            subscribeTracks = buildList {
                when (spec.downlinkMode) {
                    AoqDownlinkMode.NONE -> Unit
                    AoqDownlinkMode.PLAYBACK_OPUS_24K -> {
                        add(
                            AoqClientEngine.AoqTrackParam().apply {
                                trackType = AoqClientEngine.AoqTrackType.AoqTrackTypeAudio
                            },
                        )
                    }
                    AoqDownlinkMode.RECEIVED_PCM_SEGMENT_24K -> {
                        add(
                            AoqClientEngine.AoqTrackParam().apply {
                                trackType = AoqClientEngine.AoqTrackType.AoqTrackTypeAudio
                                trackMode = AoqClientEngine.AoqTrackMode.AoqTrackModeSegment
                            },
                        )
                    }
                }
                add(
                    AoqClientEngine.AoqTrackParam().apply {
                        trackType = AoqClientEngine.AoqTrackType.AoqTrackTypeData
                    },
                )
            }
        }

        override fun addExternalUplinkStream(sampleRateHz: Int): Boolean {
            val current = engine ?: return false
            val config = AoqClientEngine.AoqAudioExternalStreamConfig().apply {
                trackType = AoqClientEngine.AoqTrackType.AoqTrackTypeAudio
                codecType = AoqClientEngine.AoqEncoderType.AoqEncoderTypeAudioPCM
                channels = 1
                sampleRate = sampleRateHz
                playoutVolume = 0
                publishVolume = 100
                maxBufferDuration = 1000
                // 近端音频已由应用 VoiceAudioRecorder（硬件/软件 AEC）与 PlaybackEchoGuard 处理，不再二次 3A。
                enable3A = false
                enableDataDrive = true
            }
            val ret = current.addAudioExternalStream(EXTERNAL_STREAM_ID, config)
            if (ret == 0) {
                activeStreamId = EXTERNAL_STREAM_ID
                return true
            }
            Log.e(TAG, "AOQ addAudioExternalStream 失败: code=$ret")
            return false
        }

        override fun sendData(jsonBytes: ByteArray): Int {
            val current = engine ?: return -1
            val msg = AoqClientEngine.AoqDataMsg().apply {
                data = jsonBytes
            }
            return current.sendDataMsg(msg)
        }

        override fun setAudioSendEnabled(enabled: Boolean): Int {
            val current = engine ?: return -1
            return current.enableSendMediaStream(AoqClientEngine.AoqTrackType.AoqTrackTypeAudio, enabled)
        }

        override fun pushExternalPcm16(pcm16: ByteArray, sampleRateHz: Int): Int {
            val current = engine ?: return -1
            val streamId = activeStreamId ?: return -1
            val frameData = AoqClientEngine.AoqAudioFrameData().apply {
                dataPtr = pcm16
                dataSize = pcm16.size
                bytesPerSample = 2
                numOfChannels = 1
                numOfSamples = pcm16.size / 2
                samplesPerSec = sampleRateHz
            }
            return current.pushAudioExternalStreamData(streamId, frameData)
        }

        override fun interruptPlayout() {
            engine?.interruptAudioPlayer(AoqClientEngine.AoqTrackType.AoqTrackTypeAudio, 0)
        }

        override fun shutdown(spec: AoqSessionSpec) {
            val current = engine ?: return
            engine = null
            activeStreamId?.let { streamId ->
                activeStreamId = null
                runCatching { current.removeAudioExternalStream(streamId) }
            }
            when (spec.downlinkMode) {
                AoqDownlinkMode.PLAYBACK_OPUS_24K -> {
                    runCatching {
                        current.enableAudioFrameObserver(
                            false,
                            AoqClientEngine.AoqAudioSource.AoqAudioSourcePlayback,
                            AoqClientEngine.AoqAudioObserverConfig(),
                        )
                    }
                    runCatching { current.setAudioFrameObserver(null) }
                    runCatching { current.stopAudioPlayer() }
                }
                AoqDownlinkMode.RECEIVED_PCM_SEGMENT_24K -> {
                    runCatching {
                        current.enableAudioFrameObserver(
                            false,
                            AoqClientEngine.AoqAudioSource.AoqAudioSourceReceived,
                            AoqClientEngine.AoqAudioObserverConfig(),
                        )
                    }
                    runCatching { current.setAudioFrameObserver(null) }
                    runCatching { current.stopAudioPlayer() }
                }
                AoqDownlinkMode.NONE -> Unit
            }
            if (spec.uplinkMode == AoqUplinkMode.EXTERNAL_OPUS_16K) {
                runCatching { current.stopAudioCapture() }
            }
            runCatching { current.disconnect() }
            runCatching { AoqClientEngine.destroy() }
        }
    }

    private companion object {
        const val TAG = "AoqEngineCoordinator"
        const val EXTERNAL_STREAM_ID = "gimi_external_uplink"
        /** `AoqErrorCode.AoqECAudioExternalBufferFull` 的原生错误码值。 */
        const val AOQ_BUFFER_FULL_CODE = 110
        const val BUFFER_FULL_BACKOFF_MS = 20L
        const val MAX_BUFFER_FULL_RETRIES = 25
    }
}
