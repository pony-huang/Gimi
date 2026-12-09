package github.ponyhuang.gimi.domain.modelcatalog.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** 语音端点构建契约：官方默认域名写死，业务空间 ID 非空时改写专属域名，路径保持不变。 */
class SpeechEndpointsTest {

    @Test
    fun `blank workspace id falls back to official default domains`() {
        for (blank in listOf(null, "", "   ")) {
            assertEquals(SpeechEndpoints.QWEN_AUDIO_CN, SpeechEndpoints.qwenInferenceUrl(blank))
            assertEquals(SpeechEndpoints.QWEN_AUDIO_REALTIME_CN, SpeechEndpoints.qwenRealtimeUrl(blank))
        }
    }

    @Test
    fun `workspace id rewrites the host and keeps the protocol path`() {
        assertEquals(
            "https://ws-123.maas.qianwenaiapi.com/api/v1/webrtc/realtime",
            SpeechEndpoints.qwenRealtimeUrl("ws-123"),
        )
        assertEquals(
            "https://ws-123.maas.qianwenaiapi.com/api/v1/webrtc/inference",
            SpeechEndpoints.qwenInferenceUrl("ws-123"),
        )
        assertEquals(
            "https://token-plan.maas.qianwenaiapi.com/api/v1/webrtc/realtime",
            SpeechEndpoints.qwenRealtimeUrl("token-plan"),
        )
    }

    @Test
    fun `workspace id is trimmed before rewriting`() {
        assertEquals(
            "https://ws-x.maas.qianwenaiapi.com/api/v1/webrtc/realtime",
            SpeechEndpoints.qwenRealtimeUrl(" ws-x "),
        )
    }
}
