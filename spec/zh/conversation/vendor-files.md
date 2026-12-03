简体中文 · [English](../../en/conversation/vendor-files.md)

# 厂商文件网关（多协议 Files API）

面向开发人员。

本文记录厂商文件能力（上传/列出/查询/删除/下载内容）的**操作性约束与接入步骤**（实现于 2026-11-15）：术语与范围、domain 模型规则、协议分发规则、注册表联动规则，以及新增厂商或新协议时的强制步骤。后续开发必须遵循本文。

## 术语与范围

- **厂商文件网关（VendorFileGateway）**：对厂商 Files API 的统一五能力操作入口（upload / listFiles / getFile / deleteFile / getContent），domain 层唯一接口。
- **协议族（FileProtocol）**：一套厂商 Files API 的线格式约定。当前两个协议族：`OPENAI_COMPATIBLE`（DeepSeek、OpenAI 及一切兼容 OpenAI files 线格式的厂商）与 `ANTHROPIC`（Claude 及兼容其 beta files 格式的厂商）。
- **协议客户端（`FileProtocolClient`）**：为厂商与协议组合或现有通用协议实现五项 Files 操作。不支持的操作返回 `UNSUPPORTED_VENDOR`。
- **文件上传开关**：模型服务实例页的实例级 switch；开启时文档能力为 `FILE_REFERENCE`（厂商 file 引用）或 `EXTRACTED_TEXT`（厂商抽取后由本端把 Markdown 全文放进 prompt，见下文 Kimi 节），关闭时为 `PATH_TEXT`（文档不传输内容、以本地路径文本送达模型）。厂商是否提供 Files 能力由它决定，登记表只回答"用哪套协议"；新建草稿阶段随草稿落盘，落库后直接写仓库。
- **文件引用（VendorFileReference）**：`gimi-file://<vendor>/<fileId>` 私有 URI，fileId 是厂商服务器侧唯一真源；重放会话不重传。

## Domain 模型约束

> 决策依据：把 upload-only 网关演进为五能力接口而不是平行新接口，是因为同一实现类天然共享认证、endpoint 与序列化配置；拆两个接口只会让 DI 与分发翻倍。

- `VendorFileGateway` 的每个方法都把 `vendor` / `endpoint` / `apiKey` 作为**调用参数**传入，而不是按厂商绑定的 Bean。这是"兼容厂商换 endpoint 即可复用"的根基；不要把它改成按厂商的多绑定注入。
- 统一 DTO `VendorFileObject` 只收各家 FileObject 的**交集字段**（id/filename/sizeBytes/mimeType/createdAt/expiresAt）；厂商特有字段（Claude 的 `scope`/`downloadable`、OpenAI 的 `purpose`）不进模型，原样保留在 `raw: JsonObject`。调用方只写一套逻辑；不要让上层出现 `if provider == "claude"`。
- 列表分页统一为 **limit + 不透明 cursor**：实现把自家游标（OpenAI `last_id`、Claude `next_page`）原样塞进 `nextCursor`，调用方原样回传即可翻页，完全不感知各家分页协议。排序参数不进统一接口。
- 失败模型共享顶层枚举 `VendorFileFailureReason`（TIMEOUT / TOO_LARGE / NETWORK / VENDOR_ERROR / UNSUPPORTED_VENDOR / UNSUPPORTED_FORMAT / NOT_FOUND）。"文件不存在"必须用 `NOT_FOUND`（上层要程序化清理注册表残留），禁止退化成 `VENDOR_ERROR` + message 字符串解析。
- 上传请求 `VendorFileUpload` 只携带 `mimeType` / `displayName` / `filePath` / `categoryHint`（上游已知的附件类别）。厂商 purpose 的映射完全在 `VendorFilesPolicy` 实现内部决定，不向调用方暴露覆盖参数；不要把 purpose 字段加回统一模型。
- `getContent` 返回**落盘后的临时文件路径**（`VendorFileContentResult.Success.localPath`），不是 ByteArray——Android 内存敏感，OpenAI 单文件上限可达 512MB；落盘位置由实现内定，调用方负责消费后释放。
- `UploadedFileRegistry.remove(vendor, fileId, connectionScope)` 不存在时静默幂等；删除联动见下文注册表规则。

## DeepSeek 上传用途

Android 文件提供方给出的 MIME 能标识受支持的格式时，直接使用该 MIME。遇到未知或通用 MIME（如 `application/octet-stream`）时，根据文件内容识别 MIME。将最终 MIME 与支持的格式精确匹配。仍无法识别受支持的格式时，在发出请求前返回上传错误。

| 文件格式 | 默认上传用途 | 对话中的引用方式 |
| --- | --- | --- |
| JPEG、PNG、GIF、WebP | `user_data` | 图片 |
| PDF、DOC、DOCX、PPT、PPTX、BMP、TIFF | `rich_layout_recognition` | 文档 |
| 纯文本（含代码）、XLS、XLSX、EPUB、MOBI | `user_data` | 文档 |

上传用途（purpose）由 `VendorFilesPolicy` 按最终 MIME 与附件类别在实现内部映射，调用方不传覆盖值。图片按图片引用、其余按文档引用。普通聊天使用默认映射。两套兼容客户端都先发送 `purpose`，再发送 `file`。

[DeepSeek Files API](https://api-docs.deepseek.com/zh-cn/guides/files_api/) · [DeepSeek 文件解析](https://api-docs.deepseek.com/zh-cn/guides/document_parsing/)

## 协议分发与 DI

- `DefaultVendorFileGateway.resolve(vendor, protocol)` 对已注册专用客户端的厂商按厂商和协议精确匹配。不支持的协议直接返回失败。未注册专用客户端的厂商仍可使用现有协议族客户端。重复注册在构造时拒绝。
- DI 形态：`@Binds` 单绑定网关 + `@Provides @IntoSet` 收集协议客户端（`ModelAccessModule.kt`）。不要退回每厂商一个绑定。
- 共享支撑在 `FileClientSupport`：Json 配置、OkHttp（150s 超时，厂商要求 120s 内完成）、ASCII 文件名清洗、错误详情提取。
- 专用客户端管理各自的请求字段、类型校验、分页和内容下载能力。OpenAI 和 Claude 提供各自的基础协议路由。DeepSeek 注册独立的 OpenAI 和 Anthropic 兼容客户端，两者共用 DeepSeek 的上传格式规则。影响选择器或请求转换的附件能力在模型目录中声明。

## 各协议差异点

| 能力 | OpenAI 兼容协议 | Anthropic 协议 |
|---|---|---|
| 认证 | `Authorization: Bearer` | `x-api-key` + `anthropic-version` |
| 上传 purpose | 必填，按厂商映射 | DeepSeek 发送映射值。Claude 省略该字段。 |
| 列表分页 | `after` / `has_more` / `last_id` | `page` / `next_page` |
| 删除响应 | `{id, deleted: bool}` | `{id, type: "file_deleted"}` → deleted=true |
| 元数据字段 | `bytes`、`purpose` | `size_bytes`、`mime_type`、`scope`（进 raw） |
| 路径拼接 | 直接追加 `/files` | 官方基地址不含 `/v1`，`filesUrl` 自动补 `v1` 段 |

Anthropic 客户端**不发送已废弃的 beta header**；Claude Files 的状态机字段（uploading/pending/processed）不进统一模型。

## 消息侧引用直通

- OpenAI 兼容转换器（`ChatCompletionsConverters`）早已支持 `gimi-file://` 直通为 file_id 参数。
- Anthropic 转换器（`ClaudeRequestConverter`）的 FileData 分支支持两种来源：HTTP URI（原行为不变）与 `gimi-file://` 厂商引用——后者解析 fileId 后图片 → `ImageBlockParam` + `FileImageSource.of(fileId)`，PDF → `DocumentBlockParam` + `FileDocumentSource.of(fileId)`；其余 MIME 抛 `UnsupportedOperationException`。遇到 `gimi-file://` **不得**要求 HTTP 引用校验（曾经直接抛异常，开关打开后发送必崩）。
- `ServiceCatalogModels.kt` 的 `FILE_UPLOAD_TEMPLATE_IDS` 驱动 DeepSeek、Anthropic、OpenAI 和 Kimi 的服务级上传策略，`EXTRACTED_TEXT_TEMPLATE_IDS` 为 Kimi 选择 Markdown 抽取。千问按当前选择的模型和协议启用上传。
- 开关关闭（`PATH_TEXT`）时文档不随请求传输：`AttachmentResolvingModel` 把本地文档引用替换为含**绝对路径**的文本 part（文件名与 MIME 一并保留），agent 自行决定是否用环境文件导入工具（如 `import_file_to_environment`）读取；文件已不存在时才降级为占位文本。`FILE_REFERENCE` 模式下的历史本地文档草稿同样按路径文本送达。

## Kimi（Moonshot）文件接入：EXTRACTED_TEXT 与视频

Kimi 的文档问答要求把抽取出的 Markdown 放进 prompt，而不是传 file_id；purpose 仅 `file-extract` / `image` / `video` / `batch`。因此 kimi 不走 `FILE_REFERENCE`，而是独立的 `EXTRACTED_TEXT` 摄取模式。实现在 `KimiFilesPolicy` + `KimiFileClient`（vendor 独占，`vendor = "kimi"` 精确分发，protocol 回落仅兜未注册 vendor）。

- **上传约束**：单文件 100 MiB 本地预检 → `TOO_LARGE`；服务端超限返回 HTTP 400（非 413），客户端按报错正文匹配（"too large"/"file size"/"exceeds"/"100 mib"/"max size"）同样映射 `TOO_LARGE`。`application/octet-stream` 需签名探测（PDF/ZIP/OLE/ftyp/RIFF/EBML）。文档 MIME 白名单（文档集合 + text/ 前缀 + 扩展名集）；图片被 policy 拒绝（Kimi 图片不支持内容抽取，对话走既有 base64 内联路径，不经过 Files API）。中文等非 ASCII 文件名上传前压平。
- **文档摄取（EXTRACTED_TEXT）**：以 `file-extract` 上传，下载 Markdown，检查 2 MiB 上限，再以本地文档 ID 写入 `extracted_documents`。随后用远端 ID 删除厂商文件。删除失败时保留远端记录供重试，本地文档仍可发送。`AttachmentResolvingModel` 根据本地引用内联正文，正文缺失时显示占位文本。
- **视频**：kimi `uploadsVideos = true`，视频走 `FILE_REFERENCE`。附件类别 `VIDEO`，引用 URI 加 `#video` 后缀（`parse` 剥离），OpenAI 兼容转换器据此发 `{"type":"video_url","video_url":{"url":"ms://<fileId>"}}` 而非 file_id 块。视频 purpose 为 `video`。视频入口复用"选择文件"选择器（`onChooseFiles` 在 `uploadsVideos` 时追加视频 MIME），未新增独立系统相册入口。
- **列表**：Kimi 兼容格式一次性返回全量 `data`，无游标（`nextCursor` 恒 null，忽略 limit/cursor 参数）。元数据字段为 OpenAI 同构的 `bytes`/epoch/`status`。

## 千问文档附件

- 在助手模式下，千问服务的 OpenAI Chat Completions 连接选中 `qwen-long` 或 `qwen-doc-turbo` 时，显示文件上传开关。开启后可用这两个模型发送文档，单文件上限为 150 MB。
- 独立的 `QwenFileClient` 使用 `purpose=file-extract` 上传并筛选列表。`has_more` 为 true 时优先使用 `last_id`，缺失时用当前页最后一个文件 ID。打开附件时使用已有的本地归档副本。
- Chat Completions 在 system 消息中用 `fileid://<id>` 引用千问文件。Qwen-Long 支持跨轮引用。Qwen-Doc-Turbo 每次请求接收一个文档，重放历史时引用最近的文档。模型开始输出前遇到 “File parsing in progress” 时，传输层短暂重试。

## 注册表联动

- 上传与刷新按厂商及文件空间标识写入远端记录。文件空间标识由协议、端点和生效凭据生成。抽屉只观察当前文件空间。旧记录缺少连接归属时保留历史归档绑定，连接刷新后重建可见列表。
- 确认远端删除后，只移除当前文件空间的对应远端记录。历史抽取正文独立保存，删除和刷新都不会清理它。
- 刷新拉取全部分页后，在一次 Room 事务中完成增删。任一页失败或游标重复时保留当前列表。客户端将声明有下一页却缺少有效游标的响应视为失败。

## 已知坑位（重写或调试时必读）

- multipart 顺序：purpose 字段必须**先于** file part，反序被厂商拒绝；Builder 必须显式 `setType(MultipartBody.FORM)`（默认 `multipart/mixed` 会被拒）。
- 文件名 ASCII 化：Content-Disposition 文件名含非 ASCII 字符会 400，必须经 `asciiFileName()` 压平。
- HTTP 413 → `TOO_LARGE`；超时 150s。Kimi 不返回 413，超限是 HTTP 400 + 正文（见 Kimi 节）。
- K2 编译：不支持对带默认参数的构造器用 `::Class.Nested` 引用（改 lambda）；`@Serializable` 类带自定义 private companion 会在运行期反射时抛 `IllegalAccessError`；同包不同文件的同名 private DTO 报 Redeclaration（本模块按 `OpenAi*`/`Claude*` 前缀命名）。

## 同一份 DeepSeek PDF 在助手中成功，在 Chatbot 中超出输入限制

两份会话导出日志都只有一条用户消息「总结一下」。PDF 附件字段完全相同，引用同一个 `file_id`。两边都使用同一个模型服务实例、DeepSeek 官方 Anthropic Messages 端点和 `deepseek-flash`。

| 模式 | 日志结果 |
| --- | --- |
| 助手 | 正常完成。模型响应记录 `promptTokenCount = 135642`。 |
| Chatbot | HTTP 400。服务端报错 `user input too long, 100597 tokens exceeds max 32768 tokens`。 |

成功响应的输入用量和失败请求报错中的用户输入数来自不同字段，无法用两者的差值推算 PDF 增减了多少 token。32,768 tokens 是这次失败请求触发的限制。DeepSeek 公布的 `deepseek-flash` 模型上下文长度为 1M。Chatbot 导出事件中的 `SAFETY` 来自适配器对 HTTP 服务异常的通用映射，诊断时以 HTTP 报错正文为准。[DeepSeek 模型规格](https://api-docs.deepseek.com/quick_start/pricing/#model-details) · [服务异常映射](../../../data/modelaccess/src/main/java/github/ponyhuang/gimi/data/modelaccess/deepseek/llm/DeepSeekMessageChat.kt#L75)

两种模式共用厂商文档引用的发送路径。两份日志的会话配置都启用了搜索和网页读取。助手将它们声明为客户端函数，Chatbot 则将它们映射为 DeepSeek 服务端执行的 `deepseek_web_search` 和 `deepseek_read_url`。Chatbot 还会注入 `latest_reminder`，并在首次调用模型时按条件通过 `title.enabled` 请求随回复返回标题。导出的事件记录了会话配置，具体是哪项触发了限制仍需对照实际 HTTP 请求来确认。[共用附件发送逻辑](../../../data/agent/src/main/java/github/ponyhuang/gimi/data/agent/AgentChatExecution.kt#L71) · [助手工具定义](../../../domain/modelcatalog/src/main/kotlin/github/ponyhuang/gimi/domain/modelcatalog/model/OfficialToolSupport.kt#L33) · [Chatbot 工具声明](../../../data/agent/src/main/java/github/ponyhuang/gimi/data/agent/chatbot/ChatbotOfficialToolset.kt#L37) · [模式装配](../../../data/agent/src/main/java/github/ponyhuang/gimi/data/agent/AgentFactory.kt#L60)

定位时，先新建 Chatbot 会话，关闭联网搜索和网页读取，用相同的 `file_id` 和提示词重发。如果成功，保持端点、模型、思考强度和其他请求字段一致，分别只开启一个工具复测。如果仍然失败，分别去掉 `title.enabled` 和 `latest_reminder` 做单变量对照。每轮记录实际工具声明、HTTP 状态和服务端返回的 token 字段。每次都新建会话，因为 DeepSeek 会继续把之前引用的文档计入上下文。[DeepSeek 文件解析](https://api-docs.deepseek.com/zh-cn/guides/document_parsing/) · [DeepSeek Chatbot 请求参数](https://api-docs.deepseek.com/guides/build_a_chatbot/#ignored-parameters)

## 新增厂商 / 新协议的强制步骤

1. **新增现有协议族的厂商**。OpenAI 兼容厂商从 `OpenAiProtocolFileClient` 拷贝一份作为专用客户端的起点，声明 `vendor` 和 `protocol`，在专用客户端里维护厂商的线协议，复用 `FileClientSupport` 的公共逻辑。新增一处 `@IntoSet` 注册，并在模型目录中声明端点和上传能力。厂商专有消息格式留在对话协议适配器。
2. **厂商缺少的操作**。客户端实现五项操作的接口，厂商未提供的能力返回对应的 `Failure(UNSUPPORTED_VENDOR)`。
3. **全新协议**：实现协议族通用 `FileProtocolClient`（`vendor = null`）+ `@IntoSet` 绑定。现有代码零修改。
4. **新增协议客户端必须带单元测试**（MockWebServer 风格，参照 `OpenAiProtocolFileClientTest` / `ClaudeProtocolFileClientTest` / `KimiFileClientTest`），至少覆盖：multipart 字段顺序、非 ASCII 文件名、超限与 404 映射、游标映射（Kimi 为全量无游标）、统一 DTO raw 兜底。
