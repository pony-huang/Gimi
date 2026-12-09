# 语音通话验证

[English](../../en/voice/voice-call-verification.md) · 简体中文

适用读者：验证语音通话、适配器或 Android 音频变更的开发者。按仓库[验证矩阵](../testing/testing.md#默认验证范围)选择检查项。

## 自动化覆盖

| 变更范围 | 优先查看 |
|---|---|
| 切段、回声门控和音频转换 | `:core:audio` 的 `VoiceActivitySegmenterTest`、`PlaybackEchoGuardTest`、`AmbientNoiseFloorTrackerTest`、`UtteranceCommitGateTest`、`Pcm16ResamplerTest` |
| 配置继承与应用 | `:domain:voice` 的 `VoiceConfigResolverTest`、`ApplyVoiceConfigUseCaseTest`，以及 `:data:voice` 的 `DefaultVoiceConfigLookupTest`、`VoiceMemoryPreferencesTest`、`VoiceOverridePreferencesTest` |
| 通话归属、设备选择和关闭 | `:data:voice` 的 `InMemoryRealtimeVoiceCallControllerTest`、`VoiceSessionLifecycleTest`、`VoiceAudioDeviceSelectionTest`、`VoiceAudioRoutingControllerTest`、`RealtimeVoiceCallNotificationContentTest`、`UplinkFrameQueueTest`、`RealtimeUplinkPolicyTest` |
| 厂商协议和模型分派 | `:data:modelaccess` 的 `OpenAiRealtimeProtocolTest`、`QwenRealtimeProtocolTest`、`QwenRealtimeModelTest`、`QwenAoqTicketAndCoordinatorTest`、`VoiceLiveModelFactoryTest`、`SemiCascadedVoiceModelTest`、`SemiCascadedMiMoRoutingTest` 和所改厂商的语音适配器测试 |
| 历史、双工编排和保留的工具轮 | `:data:agent` 的 `AdkVoiceAudioBackendTest`、`ChatbotConversationWriterTest`、`RealtimeChatbotTranscriptTest`、`NativeRealtimeDuplexSessionTest`、`RealtimeToolRoundRunnerTest` |
| 界面状态和听写 | `:feature:chat` 的 `RealtimeVoiceViewModelTest`、`VoiceDictationCoordinatorTest`，以及 `:feature:modelsettings` 中验证全局模型可选性的 `DefaultModelSettingsRealtimeTest` |

辅助类和协议测试覆盖各自的契约。实际麦克风采集、AEC 收敛、本地开口打断、音频输出和路由恢复需要走真机集成链路。

## VAD 回归场景

| 输入或事件 | 预期行为 |
|---|---|
| 开口连续帧少于六帧 | 不触发本地打断或轮次提交。原生实时此时可能已发送音频和预卷。 |
| 清晰短语后保持安静 | 22 帧静默尾结束轮次。级联与半级联在有声帧中计算高置信语音占比。 |
| 低置信或低电平语段 | 级联与半级联跳过厂商请求。原生实时 `LOCAL_VAD_MANUAL` 在本地轮次边界提交独立门控后的上行音频；`SERVER_SEMANTIC` 由服务端语义判轮决定有效轮次，并在播放及尾音期将回声主导帧置零静音。 |
| 播放参考电平归零，或刚刚停播 | 播放和尾音期间回声门继续生效。确认收敛窗结束后，真实近端语音仍能打断。 |
| 被打断的识别或播放任务迟到 | 下一轮保留自己的字幕和音频。原生实时还需验证队列中音频先于提交，提交先于请求回复。 |

阈值和分帧场景用音频核心模块的 VAD 与回声测试验证，提交顺序用厂商协议测试验证。采集到播放的组合行为需在三条链路上分别进行真机验证。

## 真机场景

按项目的 [Android 真机流程](../testing/android-device.md)操作。每个相关场景记录链路、厂商、模型、设备及 Android 版本、音频路由。

- 对受影响的各条链路检查启动、说话、听到回复、挂断，并在绑定的 Chatbot 历史中核对输入与回复。发生打断时，按[音频管线规格](voice-call-audio-pipeline.md)核对对应的历史写入规则。
- 播放中开口打断，再静音重复。检查普通房间回声和停播后的尾音是否误触发新轮次，并测试短语和附近人声。
- 助手播报时静音、说话再取消静音。确认播放继续、输入电平归零，恢复后新语音可以打断。原生实时还需区分静音前已排队的音频与静音后的新输入。编辑通话输入框时重复检查输入暂停。
- 在可用设备上覆盖硬件 AEC 和软件回退。切换音频路由及大音量播报结束后，检查收敛、回声抑制和近端打断。分别核对 PCM 适配器输出和播放参考，包括网络块切在采样字节对中间及流结束时样本不完整的情况。
- 在采集和播放期间切换可用的扬声器、有线和蓝牙路由。断开当前设备，检查回退和提示，挂断后检查路由恢复。
- 通话中退到后台，使用通知返回通话、静音并挂断。若改动导航或输入框，检查页内挂断、返回聊天和携带附件的草稿。
- 对原生实时链路模拟断网和恢复，重连后再次开口，检查恢复的上下文和下一轮响应。测试受支持的手动输入，并确认被拒绝的输入仍可编辑。
