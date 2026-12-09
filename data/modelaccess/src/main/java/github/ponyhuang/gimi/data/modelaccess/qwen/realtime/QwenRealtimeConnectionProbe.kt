package github.ponyhuang.gimi.data.modelaccess.qwen.realtime

import github.ponyhuang.gimi.data.modelaccess.qwen.aoq.QwenAoqTicketClient
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ResolvedServiceConnection
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceConnectionResult
import github.ponyhuang.gimi.domain.modelcatalog.model.SpeechEndpoints
import github.ponyhuang.gimi.domain.voice.repository.EndpointStrategy
import github.ponyhuang.gimi.domain.voice.repository.SpeechConnectionProbe
import github.ponyhuang.gimi.domain.voice.repository.VoiceHandshakeException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 千问语音服务标识；实时与级联模型共处该服务，与模型目录中的服务 ID 一致。 */
internal const val QWEN_AUDIO_SERVICE_ID = "qwen"

/**
 * 千问 AI 平台语音服务（AOQ 凭证分配握手）的连通性探测。
 *
 * 向千问 AI 平台 `/api/v1/webrtc/realtime`（或业务空间专属域名，含 `token-plan`）发起一次轻量
 * `x-dashscope-rtc-transport: moq` 凭证分配请求：
 * - HTTP 200 且返回合法 `aoqTokenForClient` 即证明千问平台 API Key 与业务空间可用（`Succeeded`），
 *   不实际启动原生 `AoqClientEngine` 连接，因此不抢占正在进行的语音租约，也不产生媒体计费；
 * - HTTP 401/403 判为 `AuthFailed`；
 * - 其余网络超时或网关错误判为 `NetworkFailed`。
 */
@Singleton
class QwenRealtimeConnectionProbe @Inject constructor(
    private val ticketClient: QwenAoqTicketClient,
) : SpeechConnectionProbe {

    override val serviceIds: Set<String> = setOf(QWEN_AUDIO_SERVICE_ID)

    // 探测是服务级握手（校验千问平台密钥与业务空间可用性），覆盖该实例下的全部语音能力
    override val capabilities: Set<ModelCapability> = setOf(
        ModelCapability.STT,
        ModelCapability.TTS,
        ModelCapability.Realtime,
    )

    override val endpointStrategy: EndpointStrategy = EndpointStrategy.VendorOwned

    override suspend fun probe(connection: ResolvedServiceConnection): ServiceConnectionResult =
        withContext(Dispatchers.IO) {
            val probeModel = connection.modelId.trim().takeIf {
                it.isNotEmpty() && ModelCapability.Realtime in connection.model.capabilities
            } ?: PROBE_MODEL
            try {
                val ticket = withTimeoutOrNull(PROBE_TIMEOUT_MS.milliseconds) {
                    ticketClient.allocate(
                        baseUrl = SpeechEndpoints.qwenRealtimeUrl(connection.workspaceId),
                        model = probeModel,
                        apiKey = connection.apiKey.trim(),
                        workspaceId = connection.workspaceId,
                    )
                }
                if (ticket != null) ServiceConnectionResult.Succeeded else ServiceConnectionResult.NetworkFailed
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                error.toConnectionResult()
            }
        }

    private fun Throwable.toConnectionResult(): ServiceConnectionResult {
        val handshake = this as? VoiceHandshakeException ?: return ServiceConnectionResult.NetworkFailed
        return when (handshake.statusCode) {
            401, 403 -> ServiceConnectionResult.AuthFailed
            else -> ServiceConnectionResult.NetworkFailed
        }
    }

    private companion object {
        const val PROBE_MODEL = "qwen3.8-omni-flash-realtime"
        const val PROBE_TIMEOUT_MS = 15_000L
    }
}
