[简体中文](../../zh/conversation/vendor-files.md) · English

# Vendor file gateway (multi-protocol Files API)

Audience: developers.

This document holds the **operational constraints and recipes** for the vendor file capability (upload / list / retrieve / delete / download content, implemented 2026-11-15): terminology and scope, domain model rules, protocol dispatch rules, registry integration rules, and the mandatory steps when adding a vendor or a new protocol. Follow this document for future development.

## Terminology and scope

- **Vendor file gateway (`VendorFileGateway`)**: the single domain-layer entry point for the five file operations against vendor Files APIs (upload / listFiles / getFile / deleteFile / getContent).
- **File protocol (`FileProtocol`)**: the wire format of one vendor Files API family. Two families exist: `OPENAI_COMPATIBLE` (DeepSeek, OpenAI, and any vendor wire-compatible with the OpenAI files format) and `ANTHROPIC` (Claude and vendors compatible with its beta files format).
- **Protocol client (`FileProtocolClient`)** implements the five Files operations for a vendor and protocol, or for an existing generic protocol route. An unsupported operation returns `UNSUPPORTED_VENDOR`.
- **File-upload switch**: the instance-level toggle on a model service's detail page. Enabled → document capability is `FILE_REFERENCE` (vendor file references) or `EXTRACTED_TEXT` (the vendor extracts the document and this client puts the full Markdown into the prompt; see the Kimi section); disabled → `PATH_TEXT` (documents are not transferred; the model receives the local path as text). It decides *whether* a vendor offers Files at all; the registry below only answers *which protocol* to use. Saved with the initial draft when creating a new service; written directly to the repository for existing instances.
- **Vendor file reference (`VendorFileReference`)**: the private `gimi-file://<vendor>/<fileId>` URI; fileId is the single server-side source of truth and session replay never re-uploads.

## Domain model constraints

> Decision rationale: evolving the upload-only gateway into a five-operation interface (instead of a parallel new interface) because one implementation class naturally shares auth, endpoint, and serialization config; splitting into two interfaces would double DI and dispatch code.

- Every `VendorFileGateway` method takes `vendor` / `endpoint` / `apiKey` as **call parameters**, not per-vendor injected beans. This is the foundation of "compatible vendors reuse the client with a different endpoint"; never convert it to per-vendor multi-bindings.
- The unified DTO `VendorFileObject` carries only the **intersection fields** of the vendors' FileObjects (id/filename/sizeBytes/mimeType/createdAt/expiresAt); vendor-specific fields (Claude's `scope`/`downloadable`, OpenAI's `purpose`) stay out of the model and are preserved verbatim in `raw: JsonObject`. Callers write one logic path; never let `if provider == "claude"` appear upstream.
- List pagination converges on **limit + opaque cursor**: implementations stuff their own cursor (OpenAI `last_id`, Claude `next_page`) into `nextCursor` verbatim, and callers pass it back unchanged — the per-vendor pagination protocols stay invisible. Ordering parameters are not part of the unified interface.
- The failure model shares the top-level enum `VendorFileFailureReason` (TIMEOUT / TOO_LARGE / NETWORK / VENDOR_ERROR / UNSUPPORTED_VENDOR / UNSUPPORTED_FORMAT / NOT_FOUND). "File does not exist" must map to `NOT_FOUND` (upstream cleans stale registry entries programmatically); never degrade it to `VENDOR_ERROR` + message-string parsing.
- The upload request `VendorFileUpload` carries only `mimeType` / `displayName` / `filePath` / `categoryHint` (the attachment category known upstream). Purpose mapping lives entirely inside `VendorFilesPolicy` implementations; no override parameter is exposed to callers. Never add a purpose field back to the unified model.
- `getContent` returns a **temporary file path on disk** (`VendorFileContentResult.Success.localPath`), not a ByteArray — Android is memory-sensitive and OpenAI allows files up to 512MB; the on-disk location is implementation-defined and callers release the file after consuming it.
- `UploadedFileRegistry.remove(vendor, fileId, connectionScope)` is silently idempotent when the entry is missing; see the registry rules below.

## DeepSeek upload purpose

Use the MIME type reported by the Android file provider when it identifies a supported format. For an unknown or generic MIME type such as `application/octet-stream`, inspect the file content to determine its MIME type. Match the resulting MIME type exactly against the supported formats. Return an upload error before sending the request if no supported format can be identified.

| Format | Default upload purpose | Conversation reference |
| --- | --- | --- |
| JPEG, PNG, GIF, WebP | `user_data` | Image |
| PDF, DOC, DOCX, PPT, PPTX, BMP, TIFF | `rich_layout_recognition` | Document |
| Plain text (including code), XLS, XLSX, EPUB, MOBI | `user_data` | Document |

Upload purposes are mapped inside `VendorFilesPolicy` from the resolved MIME type and attachment category; callers pass no override. Images use image references, everything else uses document references. Ordinary chat uses the defaults. Both compatibility clients send `purpose` before `file`.

[DeepSeek Files API](https://api-docs.deepseek.com/zh-cn/guides/files_api/) · [DeepSeek document parsing](https://api-docs.deepseek.com/zh-cn/guides/document_parsing/)

## Protocol dispatch and DI

- `DefaultVendorFileGateway.resolve(vendor, protocol)` uses an exact vendor and protocol match for dedicated vendors. If that vendor has no client for the selected protocol, the request fails as unsupported. Vendors without a dedicated registration may use the existing protocol-family client. Duplicate registrations fail at construction.
- DI shape: one `@Binds` binding for the gateway plus `@Provides @IntoSet` collection of protocol clients (`ModelAccessModule.kt`). Never regress to one binding per vendor.
- Shared support lives in `FileClientSupport`: Json config, OkHttp (150s timeout; vendors require completion within 120s), ASCII filename sanitization, and error detail extraction.
- Dedicated clients own their request fields, file-type checks, pagination, and content-download support. OpenAI and Claude provide baseline protocol routes. DeepSeek registers dedicated OpenAI-compatible and Anthropic-compatible clients that share its upload-format policy. Declare attachment capabilities in the model catalog when they affect the picker or request conversion.

## Protocol differences

| Operation | OpenAI-compatible | Anthropic |
|---|---|---|
| Auth | `Authorization: Bearer` | `x-api-key` + `anthropic-version` |
| Upload purpose | required, mapped per vendor | DeepSeek sends its mapped purpose. Claude omits the field. |
| List pagination | `after` / `has_more` / `last_id` | `page` / `next_page` |
| Delete response | `{id, deleted: bool}` | `{id, type: "file_deleted"}` → deleted=true |
| Metadata fields | `bytes`, `purpose` | `size_bytes`, `mime_type`, `scope` (into raw) |
| Path building | append `/files` | official base URL lacks `/v1`; `filesUrl` inserts the `v1` segment |

The Anthropic client does **not** send the deprecated beta header; Claude Files state-machine fields (uploading/pending/processed) stay out of the unified model.

## Message-side reference passthrough

- The OpenAI-compatible converter (`ChatCompletionsConverters`) already passes `gimi-file://` references through as file_id parameters.
- The Anthropic converter (`ClaudeRequestConverter`) FileData branch accepts two sources: HTTP URI (original behavior unchanged) and `gimi-file://` vendor references — the latter resolves fileId and emits image → `ImageBlockParam` + `FileImageSource.of(fileId)`, PDF → `DocumentBlockParam` + `FileDocumentSource.of(fileId)`; any other MIME throws `UnsupportedOperationException`. Never require the HTTP-reference check for `gimi-file://` (it once threw outright, which crashed sending the moment the switch was enabled).
- `FILE_UPLOAD_TEMPLATE_IDS` in `ServiceCatalogModels.kt` drives the service-wide upload policy for DeepSeek, Anthropic, OpenAI, and Kimi. `EXTRACTED_TEXT_TEMPLATE_IDS` selects Markdown extraction for Kimi. Qwen's upload policy matches the selected model and protocol.
- With the switch disabled (`PATH_TEXT`) documents are never transferred with the request: `AttachmentResolvingModel` replaces the local document reference with a text part carrying the **absolute path** (plus display name and MIME); the agent decides whether to read it via the environment file-import tools (e.g. `import_file_to_environment`). Only a missing file degrades to the placeholder text. Historical local-document drafts under `FILE_REFERENCE` are delivered the same way.

## Kimi (Moonshot) file integration: EXTRACTED_TEXT and video

Kimi's document QA requires the extracted Markdown in the prompt, not a file_id; purposes are limited to `file-extract` / `image` / `video` / `batch`. Kimi therefore skips `FILE_REFERENCE` and uses the dedicated `EXTRACTED_TEXT` ingest mode. Implementation: `KimiFilesPolicy` + `KimiFileClient` (vendor-exclusive, dispatched exactly by `vendor = "kimi"`, protocol fallback only for unregistered vendors).

- **Upload constraints**: 100 MiB per-file local precheck → `TOO_LARGE`; the server rejects oversized files with HTTP 400 (not 413), and the client matches the error body ("too large"/"file size"/"exceeds"/"100 mib"/"max size") to map it to `TOO_LARGE` as well. `application/octet-stream` requires signature sniffing (PDF/ZIP/OLE/ftyp/RIFF/EBML). Document MIME whitelist (document set + text/ prefix + extension set); images are rejected by the policy (Kimi does not support image content extraction; chat images use the existing base64 inline path and never touch the Files API). Non-ASCII filenames are flattened before upload.
- **Document ingestion (EXTRACTED_TEXT)**: upload with `file-extract`, download the Markdown, enforce a 2 MiB limit, and persist under a local document ID in `extracted_documents`. Then delete the remote ID. A delete failure leaves the remote entry available for retry and the local document ready to send. `AttachmentResolvingModel` inlines the persisted Markdown for the local reference. Missing text degrades to the placeholder.
- **Video**: kimi sets `uploadsVideos = true`; video uses `FILE_REFERENCE`. The attachment category is `VIDEO`, reference URIs carry a `#video` suffix (stripped by `parse`), and the OpenAI-compatible converter emits `{"type":"video_url","video_url":{"url":"ms://<fileId>"}}` instead of a file_id block. Video upload purpose is `video`. The video entry point reuses the file picker (`onChooseFiles` appends video MIMEs when `uploadsVideos`); no separate system photo-picker entry was added.
- **Listing**: Kimi's compatible format returns the full `data` array at once with no cursor (`nextCursor` is always null; limit/cursor parameters are ignored). Metadata fields are the OpenAI-isomorphic `bytes`/epoch/`status`.

## Qwen document attachments

- In Assistant, the Qwen service shows the upload switch when an OpenAI Chat Completions connection has `qwen-long` or `qwen-doc-turbo` selected. Turning the switch on enables document attachments for those models. The per-file limit is 150 MB.
- The dedicated `QwenFileClient` uses `purpose=file-extract` for upload and list filtering. When `has_more` is true, it uses `last_id` when available and otherwise uses the final file ID on the page. The attachment viewer uses any archived local copy.
- Chat Completions sends Qwen references as `fileid://<id>` in system messages. Qwen-Long supports references across turns. Qwen-Doc-Turbo accepts one document per request and references only the latest document when replaying history. The transport briefly retries the documented “File parsing in progress” response before output starts.

## Registry integration

- Uploads and refresh write remote entries under the vendor and a file-space fingerprint derived from protocol, endpoint, and effective credential. The drawer observes only the selected file space. Existing rows with unknown ownership are hidden from the drawer, while their archived bindings remain available to historical attachments. Refresh rebuilds each connection’s visible list.
- Confirmed remote deletion removes only the matching remote row in that file space. Historical extracted documents are stored separately and survive deletion and reconciliation.
- Refresh loads every page before applying additions and removals in one Room transaction. A failed page or repeated cursor leaves the current list intact. Clients reject responses that announce further pages and omit a usable cursor.

## Known pitfalls (must-read before rewriting or debugging)

- Multipart ordering: the purpose field must come **before** the file part; the reverse order is rejected. The builder must explicitly `setType(MultipartBody.FORM)` (the default `multipart/mixed` is rejected).
- ASCII filenames: non-ASCII characters in the Content-Disposition filename return 400; sanitize through `asciiFileName()`.
- HTTP 413 → `TOO_LARGE`; timeout is 150s. Kimi never returns 413; oversize is HTTP 400 + body text (see the Kimi section).
- K2 compilation: constructor references like `::Class.Nested` are unsupported when the constructor has default parameters (use lambdas); a `@Serializable` class with a custom private companion throws `IllegalAccessError` via runtime reflection; same-package private DTOs with identical names across files trigger Redeclaration errors (this module prefixes them `OpenAi*`/`Claude*`).

## DeepSeek PDF succeeds in Assistant and exceeds the input limit in Chatbot

Two exported conversation logs recorded the same single user message, “总结一下” (summarize this), with identical PDF attachment fields and the same `file_id`. Both used the same model service instance, the official DeepSeek Anthropic Messages endpoint, and `deepseek-flash`.

| Mode | Recorded result |
| --- | --- |
| Assistant | Completed normally. The model response reported `promptTokenCount = 135642`. |
| Chatbot | HTTP 400. The service reported `user input too long, 100597 tokens exceeds max 32768 tokens`. |

The successful response's prompt usage and the failed request's user-input count come from different fields. Their difference does not measure the number of PDF tokens added or removed. The comparison shows that the 32,768-token limit applied to the failed request. DeepSeek lists a 1M model context for `deepseek-flash`. The exported Chatbot event's `SAFETY` label comes from the adapter's generic service-exception mapping. Use the HTTP error text to identify the failure. [DeepSeek model specs](https://api-docs.deepseek.com/quick_start/pricing/#model-details) · [Service-error mapping](../../../data/modelaccess/src/main/java/github/ponyhuang/gimi/data/modelaccess/deepseek/llm/DeepSeekMessageChat.kt#L75)

Both modes send the vendor attachment through the same document reference path. Both logs show search and webpage reading enabled in the session configuration. Assistant declares them as client functions. Chatbot maps them to DeepSeek's server-side `deepseek_web_search` and `deepseek_read_url` tools. Chatbot also adds `latest_reminder` and can request an inline title with `title.enabled` on the first model call. The event exports show the session configuration. Identifying the setting that triggered the limit requires comparing actual HTTP requests. [Shared attachment handling](../../../data/agent/src/main/java/github/ponyhuang/gimi/data/agent/AgentChatExecution.kt#L71) · [Assistant tool definitions](../../../domain/modelcatalog/src/main/kotlin/github/ponyhuang/gimi/domain/modelcatalog/model/OfficialToolSupport.kt#L33) · [Chatbot tool declarations](../../../data/agent/src/main/java/github/ponyhuang/gimi/data/agent/chatbot/ChatbotOfficialToolset.kt#L37) · [Mode configuration](../../../data/agent/src/main/java/github/ponyhuang/gimi/data/agent/AgentFactory.kt#L60)

To isolate the limit, resend the same `file_id` and prompt in a fresh Chatbot conversation with both web tools disabled. If it succeeds, test each tool separately, keeping the endpoint, model, reasoning setting, and other request fields fixed. If it still fails, compare requests with `title.enabled` and `latest_reminder` removed one at a time. Record the actual tool declarations, HTTP status, and returned token fields for each run. Use a fresh conversation on each run because DeepSeek retains previously referenced documents in the context. [DeepSeek file parsing](https://api-docs.deepseek.com/zh-cn/guides/document_parsing/) · [DeepSeek Chatbot request parameters](https://api-docs.deepseek.com/guides/build_a_chatbot/#ignored-parameters)

## Mandatory steps when adding a vendor or protocol

1. **New vendor using an existing protocol family**. For an OpenAI-compatible vendor, copy `OpenAiProtocolFileClient` as the starting point for a dedicated client. Set its `vendor` and `protocol`, keep the vendor’s wire behavior in that client, and reuse `FileClientSupport` for shared mechanics. Register it with one `@IntoSet` binding and declare the endpoint and upload capability in the model catalog. Keep vendor-specific message formatting in the conversation protocol adapter.
2. **Unsupported vendor operations**. Implement all five operations on the client interface and return the relevant `Failure(UNSUPPORTED_VENDOR)` for operations the vendor lacks.
3. **Brand-new protocol**: implement a protocol-family generic `FileProtocolClient` (`vendor = null`) + one `@IntoSet` binding. Zero changes to existing code.
4. **New protocol clients must ship unit tests** (MockWebServer style, see `OpenAiProtocolFileClientTest` / `ClaudeProtocolFileClientTest` / `KimiFileClientTest`) covering at least: multipart field ordering, non-ASCII filenames, oversize and 404 mapping, cursor mapping (Kimi is full-list, cursor-less), and unified-DTO raw passthrough.
