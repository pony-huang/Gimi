package github.ponyhuang.gimi.data.modelaccess.qwen.aoq

import com.google.gson.JsonObject
import kotlinx.coroutines.channels.ReceiveChannel

/**
 * AOQ 全局单例引擎的租约优先级。
 *
 * `AoqClientEngine` 为进程级全局单例：后台低优先级的消息朗读（[SYNTHESIS]）在用户主动发起
 * 听写（[RECOGNITION]）或实时语音通话（[REALTIME]）时必须被即时抢占并销毁释放。
 */
enum class AoqLeasePriority(val level: Int) {
    /** 文本转语音合成（消息朗读或级联回放单段合成）。 */
    SYNTHESIS(1),

    /** 语音转文本识别（聊天语音输入听写或级联转写）。 */
    RECOGNITION(2),

    /** 常驻全双工实时语音通话。 */
    REALTIME(3),
}

/** AOQ 音频上行通道工作模式。 */
enum class AoqUplinkMode {
    /** 不发布 Audio 轨（如纯 TTS 合成）。 */
    NONE,

    /**
     * 声明发布 Audio 轨但保持媒体上行关闭（`enableSendMediaStream(Audio, false)`），
     * 音频按官方 ASR Data 通道协议通过 `sendData` 发送。
     */
    DATA_CHANNEL_ONLY,

    /**
     * 外部采集推流模式（`isExternal = true`）：应用采集消回声后的 16 kHz 单声道 PCM16，
     * 交由 AOQ SDK 编码为 Opus 并通过 QUIC Audio 轨低延迟上行。
     */
    EXTERNAL_OPUS_16K,
}

/** AOQ 音频下行通道工作模式。 */
enum class AoqDownlinkMode {
    /** 不订阅 Audio 轨（如纯 ASR 识别）。 */
    NONE,

    /**
     * Realtime Opus 24 kHz 外部播放回调（`AoqAudioSourcePlayback`）：
     * SDK 负责 Opus 解码与抖动缓冲，解码后的 24 kHz PCM16 交给应用 `RealtimePcmPlayer` 播放。
     */
    PLAYBACK_OPUS_24K,

    /**
     * TTS PCM 24 kHz Segment 接收侧回调（`AoqAudioSourceReceived`）：
     * 按网络全速接收 24 kHz PCM16 原始块，不等待播放时钟，收齐 `task-finished` 后即可释放单例引擎。
     */
    RECEIVED_PCM_SEGMENT_24K,
}

/**
 * 单次 AOQ 传输会话的媒体与优先级规格。
 *
 * @property priority 单例引擎租约优先级。
 * @property uplinkMode 上行音频轨道与编码模式。
 * @property downlinkMode 下行音频轨道与回调源模式。
 * @property uplinkSampleRateHz 外部上行音频采样率（默认 16,000 Hz）。
 * @property downlinkSampleRateHz 外部下行音频采样率（默认 24,000 Hz）。
 */
data class AoqSessionSpec(
    val priority: AoqLeasePriority,
    val uplinkMode: AoqUplinkMode,
    val downlinkMode: AoqDownlinkMode,
    val uplinkSampleRateHz: Int = 16_000,
    val downlinkSampleRateHz: Int = 24_000,
) {
    companion object {
        /** 千问 Native Realtime 全双工会话规格（Opus 16k 上行 + Opus 24k 下行）。 */
        val Realtime = AoqSessionSpec(
            priority = AoqLeasePriority.REALTIME,
            uplinkMode = AoqUplinkMode.EXTERNAL_OPUS_16K,
            downlinkMode = AoqDownlinkMode.PLAYBACK_OPUS_24K,
        )

        /** 千问语音识别（ASR）会话规格（声明 Audio+Data 发布轨，通过 Data 轨推流）。 */
        val Recognition = AoqSessionSpec(
            priority = AoqLeasePriority.RECOGNITION,
            uplinkMode = AoqUplinkMode.DATA_CHANNEL_ONLY,
            downlinkMode = AoqDownlinkMode.NONE,
        )

        /** 千问语音合成（TTS）会话规格（Data 发布轨 + PCM 24k Segment 接收侧回调）。 */
        val Synthesis = AoqSessionSpec(
            priority = AoqLeasePriority.SYNTHESIS,
            uplinkMode = AoqUplinkMode.NONE,
            downlinkMode = AoqDownlinkMode.RECEIVED_PCM_SEGMENT_24K,
        )
    }
}

/** AOQ 会话底层传输事件，供协议层在纯 Kotlin 中消费。 */
sealed interface AoqTransportEvent {
    /** QUIC 传输通道已建立（`AoqConnectionStatusConnected`），可发送首个控制事件。 */
    data object Connected : AoqTransportEvent

    /**
     * Data 轨收到的 JSON 协议事件。
     *
     * @property payload 已解析的服务端 JSON 对象。
     */
    data class DataMessage(val payload: JsonObject) : AoqTransportEvent

    /**
     * Audio 轨回调产出的 24 kHz 单声道 PCM16 小端音频块。
     *
     * @property pcm16 已从 SDK 回调缓冲区安全拷贝出的独立字节数组。
     */
    class DownlinkAudio(val pcm16: ByteArray) : AoqTransportEvent

    /**
     * 传输层报错或异常断开。
     *
     * @property error 导致断开的底层异常。
     */
    data class Failure(val error: Throwable) : AoqTransportEvent

    /** 连接已关闭（含本地调用 [QwenAoqSession.close] 或被更高优先级会话抢占）。 */
    data object Closed : AoqTransportEvent
}

/**
 * 已获取单例租约并发起连接的千问 AOQ 会话句柄。
 *
 * 调用方必须在 `finally` 中调用 [close]，以销毁 `AoqClientEngine` 并释放全局租约。
 */
interface QwenAoqSession {
    /** 单消费者传输事件通道；会话关闭后通道结束。 */
    fun events(): ReceiveChannel<AoqTransportEvent>

    /** 通过 AOQ Data 轨发送一条 JSON 控制或协议消息。 */
    suspend fun sendData(payload: JsonObject)

    /** 开关 Audio 媒体轨上行发送（`enableSendMediaStream(Audio, enabled)`）。 */
    suspend fun setAudioSendEnabled(enabled: Boolean)

    /** 向外部音频采集流推送一帧 16 kHz 单声道 PCM16 音频。 */
    suspend fun pushExternalPcm16(pcm16: ByteArray)

    /** 用户打断时立即清空 SDK 内部音频播放缓冲（`interruptAudioPlayer`）。 */
    suspend fun interruptPlayout()

    /** 断开连接、销毁底层单例引擎并归还协调器租约（幂等）。 */
    suspend fun close()
}

/**
 * 千问 AOQ 传输层抽象。
 *
 * 生产环境由 [AndroidAoqEngineCoordinator] 驱动原生 `AoqClientEngine`；
 * JVM 单元测试通过 Fake 实现验证 Realtime、STT、TTS 协议交互而无需加载 `.so`。
 */
interface QwenAoqTransport {
    /** 按给定一次性凭证与会话规格获取引擎租约并打开 AOQ 会话。 */
    suspend fun openSession(
        ticket: QwenAoqConnectTicket,
        spec: AoqSessionSpec,
    ): QwenAoqSession
}
