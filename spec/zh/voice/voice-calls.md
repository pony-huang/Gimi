# 语音通话

[English](../../en/voice/voice-calls.md) · 简体中文

适用读者：维护 Chatbot 通话入口、语音配置或通话行为的开发者。

## 范围与归属

语音页为绑定的 Chatbot 对话提供三条链路。文字聊天的听写由 `VoiceDictationCoordinator` 处理，结果进入聊天输入框。保留的助手语音后端及其工具桥位于通话控制器公开的 Chatbot 入口之外。

| 模块 | 职责 |
|---|---|
| `:feature:chat` | 通话入口与权限流程、配置草稿、通话控件和字幕 |
| `:domain:voice` | 配置继承、通话与语音契约、失败类型 |
| `:data:voice` | 会话编排、音频路由与播放、语音能力注册表、进程级通话控制器和前台服务 |
| `:core:audio` | 麦克风采集、回声消除、VAD、切段和 PCM 工具 |
| `:data:agent` | Chatbot 历史、通话租约、模型会话编排和保留的工具桥 |
| `:data:modelaccess` | 模型工厂、厂商协议、语音适配器和连通性探测 |
| `:data:modelcatalog` | 服务模板和已配置模型目录 |

## 链路选择

| 链路 | 输入 → 回复 | 运行条件 |
|---|---|---|
| 级联 | 语音识别 → Chatbot 文本模型 → 语音合成 | 识别和合成模型，以及绑定或回退的对话模型 |
| 半级联 | 整段 WAV → 支持音频理解的 Chatbot 模型 → 语音合成 | 兼容的对话模型和有效的合成模型 |
| 原生实时 | 消回声后的音频（本地门控或连续上行） → 持久 Realtime 模型连接 → 音频 | 有效的 Realtime 模型及已注册的双工适配器 |

`VoiceGlobalDefaultsPreferences` 独立持久化语音界面的链路及各链路模型选择，与聊天默认模型设置（识别 STT / 合成 TTS）完全隔离。`VoiceConfigResolver` 从 `VoiceGlobalDefaults` 解析生效链路与模型，并按模型从历史记忆（`VoiceMemoryRepository`）解析音色，未记忆或失效时回落厂商默认。语音页内的音色选择及自定义音色增删仅作用于语音界面，不读取也不影响聊天默认朗读音色。

`InMemoryRealtimeVoiceCallController` 创建半级联会话时使用绑定的 Chatbot 模型，缺省时回退到当前助手模型。领域配置仍保存半级联理解模型字段。运行时还会检查对话模型和生效的合成模型。启动时首选链路不可用可以回退到级联，通话中切换到不支持的链路时会保留当前会话。

## 厂商注册

`VoiceCapabilityRegistry` 按服务 ID 查找合成适配器，按服务 ID 和能力查找识别适配器。缺少流式识别支持时回退到单次识别。原生实时模型需同时满足目录筛选条件并拥有已注册的双工适配器。目前 OpenAI Realtime（WebSocket）和千问 Realtime（千问 AI 平台 AOQ / QUIC 协议下的 `Qwen-Omni-Realtime` 与 `Qwen-Audio-Realtime`）实现原生链路。音色列表、端点策略、上行格式、判轮模式和探测能力以适配器声明和服务模板为准。

新增厂商时，一并验证候选模型、适配器与能力注册、音色解析和连通性探测。新增原生厂商还需确认配置应答、显式判轮模式（`LOCAL_VAD_MANUAL` 与 `SERVER_SEMANTIC`）、打断和上行契约。参见[语音通话音频管线](voice-call-audio-pipeline.md)。

## Chatbot 角色

文字和语音共用对话级角色。级联每次回复时读取角色并追加语音输出规则。原生实时建连时读取角色，后续收到新输入时可单独更新指令。切换角色会保留对话历史。

## 关联规格

- 变更采集、切段、轮次处理和历史写入时，阅读[语音通话音频管线](voice-call-audio-pipeline.md)。
- 变更权限、导航、路由、清理或重连时，阅读[语音通话会话生命周期](voice-call-session-lifecycle.md)。
- 查找自动化覆盖和真机检查项时，阅读[语音通话验证](voice-call-verification.md)。
