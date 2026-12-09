package github.ponyhuang.gimi.domain.modelcatalog.model

/**
 * 语音服务的接入端点。
 *
 * 端点由厂商自有、不可自定义：数据层（请求构造）与表现层（固定地址提示）共用同一份
 * 常量与构建函数，两边各写一份迟早会漂移。千问统一接入千问 AI 平台（`maas.qianwenaiapi.com`），
 * 支持可选业务空间与 Token Plan：ID 留空走官方默认域名（默认业务空间），填写后改写为
 * `{workspaceId}.maas.qianwenaiapi.com` 专属域名（Token Plan 填 `token-plan`），并由数据层在
 * 非 Token Plan 子业务空间下额外携带 `X-DashScope-WorkSpace` 请求头兜底。
 */
object SpeechEndpoints {
    /** 千问 AI 平台 AOQ 语音识别/合成（inference 路径）建连凭证默认端点。 */
    const val QWEN_AUDIO_CN = "https://maas.qianwenaiapi.com/api/v1/webrtc/inference"

    /** 千问 AI 平台 AOQ 实时语音/全模态（realtime 路径）建连凭证默认端点。 */
    const val QWEN_AUDIO_REALTIME_CN = "https://maas.qianwenaiapi.com/api/v1/webrtc/realtime"

    /** OpenAI Realtime 默认端点；GA 直连，模型以查询参数携带，不需要 Beta 头。 */
    const val OPENAI_REALTIME_DEFAULT = "wss://api.openai.com/v1/realtime"

    /** OpenAI 语音（识别/合成）HTTP 基址；与聊天服务共用官方域名，无官方替代端点。 */
    const val OPENAI_SPEECH_BASE_URL = "https://api.openai.com/v1"

    /** 千问 AI 平台业务空间 / Token Plan 专属域名的主机后缀。 */
    private const val QWEN_WORKSPACE_HOST_SUFFIX = ".maas.qianwenaiapi.com"

    /**
     * 千问 AOQ 语音识别/合成（inference 路径）建连凭证地址。
     *
     * @param workspaceId 千问 AI 平台业务空间 ID（或 `token-plan`）；空白视为未填写，走官方默认域名。
     */
    fun qwenInferenceUrl(workspaceId: String?): String = qwenWorkspaceUrl(QWEN_AUDIO_CN, workspaceId)

    /**
     * 千问 AOQ Realtime（Audio / Omni 实时对话）建连凭证地址；业务空间规则同 [qwenInferenceUrl]。
     *
     * @param workspaceId 千问 AI 平台业务空间 ID（或 `token-plan`）；空白视为未填写，走官方默认域名。
     */
    fun qwenRealtimeUrl(workspaceId: String?): String = qwenWorkspaceUrl(QWEN_AUDIO_REALTIME_CN, workspaceId)

    /** 业务空间 ID 非空时把默认域名主机改写为业务空间专属主机，协议与路径保持不变。 */
    private fun qwenWorkspaceUrl(defaultUrl: String, workspaceId: String?): String {
        val id = workspaceId?.trim().orEmpty()
        if (id.isEmpty()) return defaultUrl
        val scheme = defaultUrl.substringBefore("://")
        val rest = defaultUrl.substringAfter("://")
        return "$scheme://$id$QWEN_WORKSPACE_HOST_SUFFIX/${rest.substringAfter('/')}"
    }
}
