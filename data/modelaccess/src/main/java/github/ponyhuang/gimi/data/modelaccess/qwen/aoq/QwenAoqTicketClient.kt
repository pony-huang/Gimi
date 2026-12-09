package github.ponyhuang.gimi.data.modelaccess.qwen.aoq

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import github.ponyhuang.gimi.data.modelaccess.file.awaitCancellable
import github.ponyhuang.gimi.data.modelaccess.shared.voiceHttpError
import github.ponyhuang.gimi.domain.voice.repository.VoiceHandshakeException
import github.ponyhuang.gimi.domain.voice.repository.VoiceServiceException
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 千问 AOQ Relay 接入点描述，对应网关返回的 `clientRelayEndpoints` 元素。
 *
 * @property routeIndex 路由序号；网关缺省时回落为数组下标。
 * @property endpoint Relay 服务器主机或 IP。
 * @property port QUIC / UDP 接入端口。
 * @property tcpPort 可选 TCP 备用端口；网关未返回时为 0。
 */
data class QwenAoqRelayEndpoint(
    val routeIndex: Int,
    val endpoint: String,
    val port: Int,
    val tcpPort: Int = 0,
)

/**
 * 一次性千问 AOQ（AI over QUIC）客户端建连凭证。
 *
 * 每次 `AoqClientEngine.connect` 前均须向千问 AI 平台网关申请新凭证，重连不可复用旧凭证。
 *
 * @property sid 本次 AOQ 会话唯一标识（映射 `AoqConnectConfig.sid`）。
 * @property token 客户端建连令牌（映射 `AoqConnectConfig.token`）。
 * @property certFingerprint Relay TLS 证书指纹（映射 `AoqConnectConfig.certFingerprint`）。
 * @property workspaceIdHash 业务空间哈希（映射 `AoqConnectConfig.workspaceIdHash`）。
 * @property relayEndpoints 分配的 Relay 接入点列表（映射 `AoqConnectConfig.relayEndpoints`）。
 */
data class QwenAoqConnectTicket(
    val sid: String,
    val token: String,
    val certFingerprint: String,
    val workspaceIdHash: String,
    val relayEndpoints: List<QwenAoqRelayEndpoint>,
)

/**
 * 千问 AI 平台 AOQ 建连凭证分配客户端。
 *
 * 统一服务 Realtime（`/api/v1/webrtc/realtime`）与语音识别/合成（`/api/v1/webrtc/inference`）：
 * 携带 `x-dashscope-rtc-transport: moq` 请求一次性 QUIC 建连凭证，并将 HTTP 401/403
 * 映射为 [VoiceHandshakeException]，确保鉴权错误不会触发盲目退避重连。
 */
@Singleton
class QwenAoqTicketClient @Inject constructor(
    okHttpClient: OkHttpClient,
) {
    private val client = okHttpClient.newBuilder()
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .build()

    /**
     * 申请单次 AOQ 会话建连凭证。
     *
     * @param baseUrl 已按业务空间改写好的凭证端点（如 `https://maas.qianwenaiapi.com/api/v1/webrtc/realtime`）。
     * @param model 目标模型 ID（如 `qwen3.8-omni-flash-realtime`、`qwen-audio-asr-message`）。
     * @param apiKey 千问 AI 平台 API Key；若配置了多把逗号分隔 Key，取首把有效 Key。
     * @param workspaceId 可选子业务空间标识；`token-plan` 已体现在专属域名中，不重复下发业务空间头。
     */
    suspend fun allocate(
        baseUrl: String,
        model: String,
        apiKey: String,
        workspaceId: String? = null,
    ): QwenAoqConnectTicket {
        val primaryKey = apiKey.substringBefore(',').trim()
        val encodedModel = URLEncoder.encode(model, StandardCharsets.UTF_8.name())
        val separator = if ('?' in baseUrl) '&' else '?'
        val url = "${baseUrl.trim()}${separator}model=$encodedModel"
        val trimmedWorkspace = workspaceId?.trim()?.takeIf {
            it.isNotEmpty() && !it.equals(TOKEN_PLAN_WORKSPACE_ID, ignoreCase = true)
        }
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $primaryKey")
            .header("Content-Type", "application/json")
            .header(AOQ_TRANSPORT_HEADER, AOQ_TRANSPORT_MOQ)
            .apply {
                trimmedWorkspace?.let { header(WORKSPACE_HEADER, it) }
            }
            .post(EMPTY_JSON_BODY.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return client.newCall(request).awaitCancellable { response ->
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val requestError = voiceHttpError(response.code, bodyText)
                if (response.code == 401 || response.code == 403) {
                    throw VoiceHandshakeException(
                        statusCode = response.code,
                        message = "千问 AOQ 凭证鉴权失败（HTTP ${response.code}）",
                        requestError = requestError,
                    )
                }
                throw VoiceHandshakeException(
                    statusCode = response.code,
                    message = "千问 AOQ 凭证分配失败（HTTP ${response.code}）",
                    requestError = requestError,
                )
            }
            parseTicket(bodyText)
        }
    }

    private fun parseTicket(bodyText: String): QwenAoqConnectTicket {
        val root = try {
            JsonParser.parseString(bodyText) as? JsonObject
        } catch (error: JsonParseException) {
            throw IOException("千问 AOQ 凭证响应不是合法 JSON", error)
        } ?: throw IOException("千问 AOQ 凭证响应为空对象")

        // 部分网关错误可能以 HTTP 200 + 顶层 code/message 返回
        val errorCode = root.stringOrNull("code")
        if (errorCode != null && root.stringOrNull("aoqTokenForClient") == null) {
            val errorMessage = root.stringOrNull("message").orEmpty()
            throw VoiceServiceException(
                message = "千问 AOQ 凭证返回业务错误（$errorCode）",
                requestError = github.ponyhuang.gimi.domain.voice.repository.VoiceRequestError.fromProvider(
                    code = errorCode,
                    message = errorMessage,
                ),
            )
        }

        val token = root.stringOrNull("aoqTokenForClient")
            ?: throw IOException("千问 AOQ 凭证缺失 aoqTokenForClient")
        val sid = root.stringOrNull("sid")
            ?: throw IOException("千问 AOQ 凭证缺失 sid")
        val certFingerprint = root.stringOrNull("clientRelayCertFingerprint").orEmpty()
        val workspaceIdHash = (root.get("extraInfo") as? JsonObject)
            ?.stringOrNull("workspaceIdHash")
            .orEmpty()
        val endpointsArray = root.get("clientRelayEndpoints") as? JsonArray
            ?: throw IOException("千问 AOQ 凭证缺失 clientRelayEndpoints")
        val endpoints = endpointsArray.mapIndexedNotNull { index, element ->
            val obj = element as? JsonObject ?: return@mapIndexedNotNull null
            val host = obj.stringOrNull("endpoint") ?: return@mapIndexedNotNull null
            val port = obj.intOrNull("port") ?: 0
            if (port <= 0) return@mapIndexedNotNull null
            val routeIndex = obj.intOrNull("route_index") ?: index
            val tcpPort = obj.intOrNull("tcp_port") ?: 0
            QwenAoqRelayEndpoint(
                routeIndex = routeIndex,
                endpoint = host,
                port = port,
                tcpPort = tcpPort,
            )
        }
        if (endpoints.isEmpty()) {
            throw IOException("千问 AOQ 凭证未返回可用的 Relay 接入点")
        }
        return QwenAoqConnectTicket(
            sid = sid,
            token = token,
            certFingerprint = certFingerprint,
            workspaceIdHash = workspaceIdHash,
            relayEndpoints = endpoints,
        )
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.intOrNull(key: String): Int? =
        get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() }

    companion object {
        const val AOQ_TRANSPORT_HEADER = "x-dashscope-rtc-transport"
        const val AOQ_TRANSPORT_MOQ = "moq"
        const val WORKSPACE_HEADER = "X-DashScope-WorkSpace"
        private const val TOKEN_PLAN_WORKSPACE_ID = "token-plan"
        private const val EMPTY_JSON_BODY = "{}"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
