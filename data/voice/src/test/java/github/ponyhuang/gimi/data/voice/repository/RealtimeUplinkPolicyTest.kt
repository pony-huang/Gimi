package github.ponyhuang.gimi.data.voice.repository

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 服务端语义判轮（`SERVER_SEMANTIC`）上行帧策略边界：
 * 播报/尾音风险期内的回声主导帧（`gatedProbability == 0f`）必须置零，真实近端人声与非播报期帧必须原样放行。
 */
class RealtimeUplinkPolicyTest {

    @Test
    fun `echo dominated frame during playback or tail risk is zero filled`() {
        val leakedEcho = byteArrayOf(12, -34, 56, -78)
        val result = selectServerSemanticUplinkFrame(
            frame = leakedEcho,
            gatedProbability = 0f,
            echoRiskWindow = true,
        )

        assertArrayEquals(byteArrayOf(0, 0, 0, 0), result)
        // 原始复用缓冲不得被原地清零污染后续处理
        assertArrayEquals(byteArrayOf(12, -34, 56, -78), leakedEcho)
    }

    @Test
    fun `near end speech overcoming echo passes through unchanged`() {
        val bargeInSpeech = byteArrayOf(40, 20, -30, 10)
        val result = selectServerSemanticUplinkFrame(
            frame = bargeInSpeech,
            gatedProbability = 0.82f,
            echoRiskWindow = true,
        )

        assertSame(bargeInSpeech, result)
    }

    @Test
    fun `ambient and speech frames outside playback echo risk window pass through continuously`() {
        val ambient = byteArrayOf(1, 0, -1, 0)
        val result = selectServerSemanticUplinkFrame(
            frame = ambient,
            gatedProbability = 0f,
            echoRiskWindow = false,
        )

        assertSame(ambient, result)
    }
}
