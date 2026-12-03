package github.ponyhuang.gimi.domain.modelcatalog.model

import java.net.URI
import java.net.URISyntaxException

/** 千问 AI 平台音色复刻的目标模型与本地样本约束。 */
object QwenVoiceCloning {
    const val HOST = "maas.qianwenaiapi.com"
    const val DEFAULT_MODEL = "qwen-audio-3.1-tts-plus"
    const val MIN_AUDIO_DURATION_MS = 5_000L
    const val MAX_AUDIO_DURATION_MS = 60_000L
    const val MAX_AUDIO_BYTES = 10_000_000L
    const val MAX_PREVIEW_TEXT_LENGTH = 1000

    val ttsModels: Set<String> = setOf(
        DEFAULT_MODEL, "qwen-audio-3.1-tts-flash", "qwen-audio-3.0-tts-plus", "qwen-audio-3.0-tts-flash",
    )
    val targetModels: Set<String> = ttsModels + setOf(
        "qwen-audio-3.1-realtime-plus", "qwen-audio-3.1-realtime-flash",
        "qwen-audio-3.0-realtime-plus", "qwen-audio-3.0-realtime-flash",
    )

    private val prefixPattern = Regex("[A-Za-z0-9]{1,10}")

    fun isValidPrefix(prefix: String): Boolean = prefixPattern.matches(prefix)

    fun isPlatformEndpoint(endpoint: String): Boolean {
        val uri = try {
            URI(endpoint.trim())
        } catch (_: URISyntaxException) {
            return false
        }
        return uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals(HOST, ignoreCase = true) && uri.userInfo == null && uri.port in setOf(-1, 443)
    }
}
