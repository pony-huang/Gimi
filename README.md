<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/icon-dark.png" />
  <img src="docs/icon-light.png" width="192" alt="Gimi" />
</picture>

# Gimi

**Gimi 是一款开源 Android AI 助手，支持自选模型、语音通话、A2UI 交互卡片，并可通过插件和外部工具扩展。**

[![CI](https://github.com/pony-huang/Gimi/actions/workflows/ci.yml/badge.svg)](https://github.com/pony-huang/Gimi/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/pony-huang/Gimi)](https://github.com/pony-huang/Gimi/releases/latest)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)

[English](README.en.md) · 简体中文

</div>

## 主要能力

- **双对话模式**：用 **Chatbot** 日常聊天、改写文字或自定义角色。用 **助手** 查日程、设闹钟、找文件，或配合已启用的工具完成任务。
- **A2UI 交互卡片**：助手可以在聊天里生成可操作的卡片。你可以直接点播歌曲、浏览歌单、调节音量或开关手电筒，也能用卡片查看天气。
- **语音通话**：在 **Chatbot** 里边说边聊。文字和语音共用对话和角色，回复时可以开口打断，也可以切到后台继续通话。支持按模型选择音色（含千问、MiniMax 音色复刻），麦克风按钮还能把口述转成文字。
- **联网搜索与文件问答**：使用支持的服务查网页、总结文档，对同一份已上传的文件继续追问。支持图片的模型也能回答拍摄照片或相册图片里的问题。
- **手机工具与后台任务**：让助手管理日历、闹钟或手机设置。选择 **请求批准** 后，需要确认的操作会等你同意。部分任务可以在后台继续，并通过通知请求确认或提醒你查看结果。
- **个性化与记忆**：为每个对话选择模型和可用工具，按需调整思考强度。开启记忆后，可让 Gimi 参考保存在本机或 Mem0 云端的信息。
- **搜索历史与朗读回复**：从左上角搜索旧对话并接着聊，也可以开启自动朗读。

## 界面预览

### 对话与历史

支持助手与 Chatbot 双模式切换、自定义角色、深色主题与对话历史检索。

<div align="center">
<table>
<tr>
<td><img src="docs/screenshots/assistant-chat.jpg" width="220" alt="助手对话" /><br /><sub>助手对话</sub></td>
<td><img src="docs/screenshots/chatbot-persona.jpg" width="220" alt="Chatbot 角色对话" /><br /><sub>Chatbot 角色对话</sub></td>
<td><img src="docs/screenshots/chatbot-mode-dark.png" width="220" alt="Chatbot 深色模式" /><br /><sub>Chatbot 深色模式</sub></td>
<td><img src="docs/screenshots/conversation-drawer.png" width="220" alt="对话历史" /><br /><sub>对话历史</sub></td>
</tr>
</table>
</div>

### 文件、音色与语音通话

支持文档上传追问、千问与 MiniMax 音色复刻，以及明暗双主题的实时语音通话。

<div align="center">
<table>
<tr>
<td><img src="docs/screenshots/chatbot-file-summary.png" width="220" alt="Chatbot 文件总结" /><br /><sub>Chatbot 文件总结</sub></td>
<td><img src="docs/screenshots/voice-cloning.jpg" width="220" alt="千问音色复刻" /><br /><sub>千问音色复刻</sub></td>
<td><img src="docs/screenshots/voice-cascaded.png" width="220" alt="语音通话" /><br /><sub>语音通话</sub></td>
<td><img src="docs/screenshots/voice-cascaded-dark.png" width="220" alt="语音通话深色模式" /><br /><sub>语音通话深色模式</sub></td>
</tr>
</table>
</div>

### A2UI 交互卡片

在对话中直接渲染可交互的原生卡片，支持音乐控制、内容检索结果展示等场景。

<div align="center">
<table>
<tr>
<td><img src="docs/screenshots/a2ui-spotify-card.jpg" width="220" alt="A2UI 音乐播放卡片" /><br /><sub>A2UI 音乐播放卡片</sub></td>
<td><img src="docs/screenshots/a2ui-xhs-search.jpg" width="220" alt="A2UI 小红书搜索结果卡片" /><br /><sub>A2UI 小红书搜索结果卡片</sub></td>
</tr>
</table>
</div>

### 模型服务与扩展

内置多家模型服务配置、插件管理、本地 Linux 环境执行命令以及通过 Shizuku 在后台操作其他应用。

<div align="center">
<table>
<tr>
<td><img src="docs/screenshots/add-service.jpg" width="220" alt="添加模型服务" /><br /><sub>添加模型服务</sub></td>
<td><img src="docs/screenshots/plugins.jpg" width="220" alt="插件管理" /><br /><sub>插件管理</sub></td>
<td><img src="docs/screenshots/local-environment.jpg" width="220" alt="本地 Linux 环境" /><br /><sub>本地 Linux 环境</sub></td>
<td><img src="docs/screenshots/mobileuse-background-control.png" width="220" alt="在后台操作其他应用" /><br /><sub>在后台操作其他应用</sub></td>
</tr>
</table>
</div>

## 扩展能力

| 扩展 | 用途与条件 |
|---|---|
| **外部工具（MCP）** | 连接已配置的外部服务，让助手使用它提供的工具。 |
| **远程助手（A2A）** | 把任务交给你已连接的其他 AI 助手。 |
| **插件** | 在 **设置 → 插件** 中添加和管理地图、音乐、社区等功能。 |
| **技能** | 添加说明和资源，让助手按指定步骤完成某类任务。 |
| **运行环境** | 可以在手机上的本地 Linux 环境（含独立交互终端）或借助 E2B 云服务处理文件、运行脚本。 |
| **Shizuku** | 完成设置并授予所需权限后，助手可以在后台操作其他应用。需要支持图片的模型。 |
| **AppFunctions** | 在支持的 Android 16 或更新版本设备上，经系统授权后可以使用其他应用开放的功能。 |

现有插件：

| 插件 | 能力 |
|---|---|
| 地图 | 接入百度地图、高德地图或腾讯地图，查地点、找附近的店和规划路线。 |
| Spotify | 搜索、播放、歌单和音乐库 |
| 知乎 | 搜索、热榜、直答、知识库和文档任务 |
| V2EX | 节点、主题、回复、通知和账号信息 |
| 微博 | 热搜、智搜摘要、超话、微博和评论 |
| 小红书 | 登录、浏览、搜索、互动和发布图文/视频 |
| 网易云音乐 | 登录、搜索、歌词和歌单 |

部分插件需要登录、授权或填写对应平台的 API 密钥。

## 快速上手

你需要一台运行 **Android 14 或更新版本**的设备，以及一个 **API 密钥**。API 密钥是你从 AI 服务商获取的一串字符，Gimi 用它来连接你的 AI 服务。服务商可能按用量收费。

1. 打开 [Gimi 下载页](https://github.com/pony-huang/Gimi/releases/latest)，下载适合你设备的 Gimi 安装包（APK），在手机上打开并安装。
2. 在 Gimi 里打开 **设置 → 模型服务**，添加服务商，填入 API 密钥，选一个对话模型。测试连接后，确认服务已启用。
3. 在 **设置 → 默认模型** 选择聊天用的默认模型。回到首页，发一句「帮我写一条请假消息」试试。

### 对话与语音工作流

- **助手模式**：在首页顶部切换到 **助手**，点输入框旁的 **+** 添加照片、文件或工具。选择 **请求批准** 后，需要确认的操作会等你同意。
- **Chatbot 模式**：在首页顶部切换到 **Chatbot**，可以选择或自定义聊天角色，也可以用支持的服务联网搜索和总结文件。
- **语音通话**：在 **设置 → 默认模型** 配好语音模型后，从 **Chatbot** 打开语音对话并点 **开始通话**。也可以用输入框旁的麦克风把语音转成文字。

## 模型与官方工具

### 服务连接

应用内置 OpenAI、Anthropic（Claude）、DeepSeek、Moonshot（Kimi）、GLM、MiniMax、MiMo 和千问（Qwen）的配置。你可以添加多个服务，也可以为不同对话选择不同模型。联网搜索、文件上传和语音等功能取决于你选用的服务和模型。

内置预设：<img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/openai.svg" width="16" alt="OpenAI" /> **OpenAI** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/anthropic.svg" width="16" alt="Anthropic" /> **Anthropic** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/deepseek-color.svg" width="16" alt="DeepSeek" /> **DeepSeek** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/kimi-color.svg" width="16" alt="Kimi" /> **Kimi** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/zhipu-color.svg" width="16" alt="GLM" /> **GLM** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/minimax-color.svg" width="16" alt="MiniMax" /> **MiniMax** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/xiaomimimo.svg" width="16" alt="MiMo" /> **MiMo** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/qwen-color.svg" width="16" alt="Qwen" /> **千问 Qwen**

### 文件上传

OpenAI、Anthropic、DeepSeek、Kimi、千问（Qwen）和 MiniMax 等服务支持文件上传，可在服务详情开启。上传后可以在同一对话里继续追问，也可以查看和删除已上传的文件。

### 官方服务商工具

部分服务商还提供联网搜索、读取网页、生成图片或音色复刻等工具。可在 **设置 → 模型服务** 中打开所需的工具，再到聊天里的 **添加到聊天 → 官方工具** 选择要用的工具（选择会自动记住，无需每次新建对话重复选择）。

| 服务商 | 官方工具 |
|---|---|
| DeepSeek | 联网搜索、网页抓取 |
| Anthropic | 联网搜索 |
| MiniMax | 联网搜索、文生图、参考图生成、音色复刻 |
| GLM | 联网搜索、网页读取 |
| Kimi | 联网搜索、网页抓取 |
| 千问（Qwen） | 音色复刻 |

## 隐私与权限

Gimi 将对话、附件和设置保存在设备上。使用 AI 服务、文件上传、云端记忆或插件时，相关内容会按功能需要发送给对应服务，数据由各服务按自己的隐私政策处理。

Gimi 会在需要时请求麦克风、日历等权限，你可以在 Android 设置中撤销。搜索共享存储里的文档需要 Android 的「所有文件访问权限」。[隐私政策](https://github.com/pony-huang/Gimi/wiki/Privacy-Policy)

## 贡献与文档

- 查看最近有哪些变化。[更新日志](CHANGELOG.md)
- 反馈问题或提出功能建议。[问题反馈](https://github.com/pony-huang/Gimi/issues)
- 查阅开发规范或了解如何参与项目。[项目规格](spec/zh/) · [贡献指南](CONTRIBUTING.md)

## 致谢

- [GetStream/chat-ai-samples](https://github.com/GetStream/chat-ai-samples)
- [mikepenz/multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer)
- [google/adk-kotlin](https://github.com/google/adk-kotlin)
- [MediaPipe Text Embedder（Android）](https://developers.google.com/edge/mediapipe/solutions/text/text_embedder/android)
- [xpzouying/xiaohongshu-mcp](https://github.com/xpzouying/xiaohongshu-mcp)
- [V2EX API](https://www.v2ex.com/go/v2exapi)
- [知乎开放平台](https://developer.zhihu.com/docs)
- [网易云音乐 ncm-cli](https://music.163.com/st/ncmcli)
- [RikkaApps/Shizuku](https://shizuku.rikka.app)
- [Iconify](https://iconify.design)
- [lobehub/lobe-icons](https://github.com/lobehub/lobe-icons)

## 开源协议

[Apache License 2.0](LICENSE)
