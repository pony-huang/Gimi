package github.ponyhuang.gimi.data.voice.repository

/**
 * 服务端语义判轮（[github.ponyhuang.gimi.domain.voice.repository.RealtimeTurnMode.SERVER_SEMANTIC]）下的上行帧选择策略。
 *
 * 在 AOQ 全双工连续音频流中，服务端 `smart_turn_v2` / `semantic_vad` 需要连续时钟帧来精确判断语义边界，
 * 且服务端 VAD 过滤掉的静音帧不计音频 Token。但手机扬声器外放时，硬件/软件 AEC 未消干净的残余回声一旦原样
 * 流入服务端，会被误判为用户开口而触发自打断。
 *
 * 因此：当本地处于播报中或播完尾音风险期（`echoRiskWindow == true`），且本地回声门控判定当前帧为回声主导
 * （`gatedProbability <= 0f`）时，用等长全零静音帧替换原始帧；一旦检测到真实近端人声压过回声（`gatedProbability > 0f`）
 * 或不在回声风险期，立即原样放行真实麦克风消回声帧。
 */
internal fun selectServerSemanticUplinkFrame(
    frame: ByteArray,
    gatedProbability: Float,
    echoRiskWindow: Boolean,
): ByteArray = if (echoRiskWindow && gatedProbability <= 0f) {
    ByteArray(frame.size)
} else {
    frame
}
