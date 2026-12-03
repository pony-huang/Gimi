<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/icon-dark.png" />
  <img src="docs/icon-light.png" width="192" alt="Gimi" />
</picture>

# Gimi

**Gimi is an open-source AI assistant for Android with your choice of models, voice calls, A2UI interactive cards, and extensions for plugins and external tools.**

[![CI](https://github.com/pony-huang/Gimi/actions/workflows/ci.yml/badge.svg)](https://github.com/pony-huang/Gimi/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/pony-huang/Gimi)](https://github.com/pony-huang/Gimi/releases/latest)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)

English · [简体中文](README.md)

</div>

## Features

- **Two chat modes**: Use **Chatbot** to chat, rewrite text, or customize a character. Use **Assistant** to check your calendar, set alarms, find files, or complete tasks with the tools you enable.
- **A2UI interactive cards**: Assistant can create cards you can use right in the chat. Play music, browse playlists, adjust the volume, toggle the flashlight, or check the weather.
- **Voice calls**: Talk out loud in **Chatbot**, with the same conversation and character as in text chat. You can interrupt a reply or keep talking while using another app, choose model-specific voices (including voice cloning for Qwen and MiniMax), or use the microphone button to dictate a message.
- **Web search and file questions**: With a supported service, search the web, summarize a document, or ask follow-up questions about an uploaded file. If your model supports images, you can also ask about a photo you take or pick from your gallery.
- **Phone tools and background tasks**: Ask Assistant to manage your calendar, alarms, or phone settings. With **Request approval** enabled, actions that need confirmation wait for your approval. Some tasks can continue in the background and notify you when approval is needed or the task is complete.
- **Personalization and memory**: Choose models and tools for individual chats and adjust how much the model thinks when that option is available. Turn on memory to let Gimi use information saved on your device or in the cloud with Mem0.
- **Chat history and read-aloud**: Search for past chats from the top-left corner and pick up where you left off. You can also turn on automatic read-aloud for replies.

## Screenshots

### Chat & History

Switch between Assistant and Chatbot modes, customize characters, use dark theme, and browse conversation history.

<div align="center">
<table>
<tr>
<td><img src="docs/screenshots/assistant-chat.jpg" width="220" alt="Assistant chat" /><br /><sub>Assistant chat</sub></td>
<td><img src="docs/screenshots/chatbot-persona.jpg" width="220" alt="Chatbot persona" /><br /><sub>Chatbot persona</sub></td>
<td><img src="docs/screenshots/chatbot-mode-dark.png" width="220" alt="Chatbot in dark mode" /><br /><sub>Chatbot in dark mode</sub></td>
<td><img src="docs/screenshots/conversation-drawer.png" width="220" alt="Conversation history" /><br /><sub>Conversation history</sub></td>
</tr>
</table>
</div>

### Files, Voice & Calls

Upload documents for follow-up Q&A, clone voices with Qwen or MiniMax, and make voice calls in light or dark mode.

<div align="center">
<table>
<tr>
<td><img src="docs/screenshots/chatbot-file-summary.png" width="220" alt="Chatbot file summary" /><br /><sub>Chatbot file summary</sub></td>
<td><img src="docs/screenshots/voice-cloning.jpg" width="220" alt="Qwen voice cloning" /><br /><sub>Qwen voice cloning</sub></td>
<td><img src="docs/screenshots/voice-cascaded.png" width="220" alt="Voice call" /><br /><sub>Voice call</sub></td>
<td><img src="docs/screenshots/voice-cascaded-dark.png" width="220" alt="Voice call, dark mode" /><br /><sub>Voice call, dark mode</sub></td>
</tr>
</table>
</div>

### A2UI Interactive Cards

Render interactive native cards inline in chat for playback controls, search results, and more.

<div align="center">
<table>
<tr>
<td><img src="docs/screenshots/a2ui-spotify-card.jpg" width="220" alt="A2UI music playback card" /><br /><sub>A2UI music playback card</sub></td>
<td><img src="docs/screenshots/a2ui-xhs-search.jpg" width="220" alt="A2UI Xiaohongshu search card" /><br /><sub>A2UI Xiaohongshu search card</sub></td>
</tr>
</table>
</div>

### Models & Extensions

Configure built-in model providers, manage plugins, run commands in a local Linux environment, and operate other apps in the background with Shizuku.

<div align="center">
<table>
<tr>
<td><img src="docs/screenshots/add-service.jpg" width="220" alt="Add service" /><br /><sub>Add service</sub></td>
<td><img src="docs/screenshots/plugins.jpg" width="220" alt="Plugins" /><br /><sub>Plugins</sub></td>
<td><img src="docs/screenshots/local-environment.jpg" width="220" alt="Local Linux environment" /><br /><sub>Local Linux environment</sub></td>
<td><img src="docs/screenshots/mobileuse-background-control.png" width="220" alt="Control another app in the background" /><br /><sub>Background app control</sub></td>
</tr>
</table>
</div>

## Extensions

| Extension | What it does |
|---|---|
| **External tools (MCP)** | Connect a service so Assistant can use the tools it provides. |
| **Remote assistants (A2A)** | Hand off tasks to another AI assistant you have connected. |
| **Plugins** | Add and manage maps, music, and community features under **Settings → Plugins**. |
| **Skills** | Add instructions and resources so Assistant can follow specific steps for a task. |
| **Execution environments** | Work with files and run scripts in a local Linux environment on your phone (with a standalone terminal) or through the E2B cloud service. |
| **Shizuku** | With setup, permissions, and a model that supports images, Assistant can operate other apps in the background. |
| **AppFunctions** | On supported devices running Android 16 or later, use features that other apps make available, with system authorization. |

Available plugins:

| Plugin | Capabilities |
|---|---|
| Maps | Connect Baidu Maps, Amap, or Tencent Maps to look up places, find nearby shops, and plan routes. |
| Spotify | Search, playback, playlists, and library |
| Zhihu | Search, hot lists, synthesized answers, knowledge bases, and document tasks |
| V2EX | Nodes, topics, replies, notifications, and account information |
| Weibo | Trending searches, AI summaries, Super Topics, posts, and comments |
| Xiaohongshu | Sign-in, feeds, search, interactions, and image/video publishing |
| NetEase Cloud Music | Sign-in, search, lyrics, playlists |

Some plugins require you to sign in, grant permission, or enter an API key from the service they connect to.

## Getting started

You’ll need a device running **Android 14 or later** and an **API key**. An API key is a code you get from an AI provider so Gimi can connect to that service. Your provider may charge you based on usage.

1. Open the [Gimi download page](https://github.com/pony-huang/Gimi/releases/latest), download the Gimi installer (APK) for your device, and open it on your phone to install.
2. In Gimi, go to **Settings → Models**, add your provider, enter your API key, and choose a chat model. Test the connection and make sure the service is enabled.
3. Under **Settings → Default models**, choose your default chat model. Go back to the main screen and try asking, “Help me write a message asking for a day off.”

### Chat and voice workflows

- **Assistant mode**: Switch to **Assistant** at the top of the main screen. Tap **+** by the message box to add photos, files, or tools. With **Request approval** enabled, actions that require confirmation wait for your approval.
- **Chatbot mode**: Switch to **Chatbot** at the top of the main screen. Pick or customize a chat character, search the web, or summarize files if your service supports those features.
- **Voice calls**: Set up voice models under **Settings → Default models**, then open the voice conversation screen in **Chatbot** and tap **Start call**. You can also use the microphone by the message box to turn speech into text.

## Models and official tools

### Service connections

Gimi has built-in setup options for OpenAI, Anthropic (Claude), DeepSeek, Moonshot (Kimi), GLM, MiniMax, MiMo, and Qwen. You can add multiple services and pick a different model for each conversation. Features such as web search, file uploads, and voice depend on the service and model you choose.

Presets: <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/openai.svg" width="16" alt="OpenAI" /> **OpenAI** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/anthropic.svg" width="16" alt="Anthropic" /> **Anthropic** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/deepseek-color.svg" width="16" alt="DeepSeek" /> **DeepSeek** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/kimi-color.svg" width="16" alt="Kimi" /> **Kimi** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/zhipu-color.svg" width="16" alt="GLM" /> **GLM** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/minimax-color.svg" width="16" alt="MiniMax" /> **MiniMax** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/xiaomimimo.svg" width="16" alt="MiMo" /> **MiMo** · <img src="https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-svg/icons/qwen-color.svg" width="16" alt="Qwen" /> **Qwen**

### File uploads

Services such as OpenAI, Anthropic, DeepSeek, Kimi, Qwen, and MiniMax support file uploads, which you can enable in the service details. You can ask follow-up questions about a file in the same conversation, or view and delete uploaded files.

### Official provider tools

Some providers also offer tools to search the web, read pages, generate images, or clone voices. Enable the tools you need under **Settings → Models**, then open **Add to chat → Official tools** in a conversation to choose which ones to use (your choices are saved automatically for new conversations).

| Provider | Official tools |
|---|---|
| DeepSeek | Web search and fetch |
| Anthropic | Web search |
| MiniMax | Web search, text-to-image, reference-image generation, voice cloning |
| GLM | Web search and webpage reading |
| Kimi | Search and web fetch |
| Qwen | Voice cloning |

## Privacy and permissions

Gimi stores conversations, attachments, and settings on your device. When you use an AI service, upload a file, use cloud memory, or use a plugin, relevant data goes to the service that handles the request. Each service applies its own privacy policy.

Gimi asks for permissions such as microphone or calendar access when needed. You can revoke them in Android settings. Searching for documents in shared storage requires Android’s **All files access** permission. [Privacy policy](https://github.com/pony-huang/Gimi/wiki/Privacy-Policy)

## Contributing and documentation

- See what changed in recent releases. [Changelog (Chinese)](CHANGELOG.md)
- Report a problem or suggest a feature. [GitHub Issues](https://github.com/pony-huang/Gimi/issues)
- Read the technical specs or learn how to contribute. [Project specs](spec/en/) · [Contributing](CONTRIBUTING.md)

## Thanks

- [GetStream/chat-ai-samples](https://github.com/GetStream/chat-ai-samples)
- [mikepenz/multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer)
- [google/adk-kotlin](https://github.com/google/adk-kotlin)
- [MediaPipe Text Embedder for Android](https://developers.google.com/edge/mediapipe/solutions/text/text_embedder/android)
- [xpzouying/xiaohongshu-mcp](https://github.com/xpzouying/xiaohongshu-mcp)
- [V2EX API](https://www.v2ex.com/go/v2exapi)
- [Zhihu Open Platform](https://developer.zhihu.com/docs)
- [NetEase Cloud Music ncm-cli](https://music.163.com/st/ncmcli)
- [RikkaApps/Shizuku](https://shizuku.rikka.app)
- [Iconify](https://iconify.design)
- [lobehub/lobe-icons](https://github.com/lobehub/lobe-icons)

## License

[Apache License 2.0](LICENSE)
