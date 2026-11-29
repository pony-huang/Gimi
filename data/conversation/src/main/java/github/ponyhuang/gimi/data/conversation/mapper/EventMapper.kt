package github.ponyhuang.gimi.data.conversation.mapper

import github.ponyhuang.gimi.domain.conversation.model.WebCitationMetadata
import com.google.adk.kt.events.Event
import com.google.adk.kt.sessions.Session
import com.google.adk.kt.types.FunctionCall
import com.google.adk.kt.types.FunctionResponse
import com.google.adk.kt.types.Part
import android.util.Log
import github.ponyhuang.gimi.domain.conversation.model.FunctionCallView
import github.ponyhuang.gimi.domain.conversation.model.FunctionResponseView
import github.ponyhuang.gimi.domain.conversation.model.AdkRequestConfirmationToolName
import github.ponyhuang.gimi.domain.conversation.model.FileAttachment
import github.ponyhuang.gimi.domain.conversation.model.AttachmentCategory
import github.ponyhuang.gimi.domain.conversation.model.VendorFileReference
import github.ponyhuang.gimi.domain.conversation.model.Message
import github.ponyhuang.gimi.domain.conversation.model.MessageRole
import github.ponyhuang.gimi.domain.conversation.model.NATIVE_REALTIME_TRANSCRIPT_METADATA_KEY
import github.ponyhuang.gimi.domain.conversation.model.isLocalFileSearchTool
import github.ponyhuang.gimi.domain.conversation.model.parseLocalFileSearchResult
import github.ponyhuang.gimi.domain.conversation.model.Messages
import github.ponyhuang.gimi.domain.conversation.model.UserInputToolCallNames
import github.ponyhuang.gimi.domain.conversation.model.TextPart
import java.io.File
import github.ponyhuang.gimi.domain.a2ui.A2uiGenerationTaskCodec
import github.ponyhuang.gimi.domain.conversation.usecase.updateA2uiTask
import github.ponyhuang.gimi.domain.conversation.usecase.interruptA2uiTasks

/**
 * ADK `Event` ↔ UI `Message` 的映射工具。
 *
 * `ChatViewModel` 在 streaming 时按"partial → merge → addTextToParts"reducer 构造 `Message`；
 * 进程重启后从 Room 拉回 `Session.events` 时同样要还原成 `Message` 喂给 UI —
 * 两条路径 MUST 共用同一映射规则，保证 `Event.id → Message.id`、`TextPart.id` 在运行时与历史回放时保持一致。
 *
 * 设计：
 * - `Message.id` = `Event.id`（不是新生成的 UUID），让 Compose LazyColumn 的 `key = message.id` 在重渲染时稳定。
 * - `TextPart.id` 由 `Event.id + ":" + 消息内文本段序号` 派生；同一 Event 在 reducer 与 repository
 *   路径下生成相同的 id，且同一消息内思考段与正文段必然不同 id（详见 [appendTextPart]）。
 * - 空内容 Event（无 text part、无 tool call/response、无 error）返回 `null`，调用方负责 filter — 与 `ChatViewModel.appendCompleteEvent` 的"空 Event 跳过"行为一致。
 */
object EventMapper {

    /**
     * 单个 Event → Message。
     *
     * 规则：
     * - 错误事件（`errorCode` 或 `errorMessage` 非空）→ Message with `error` 字段，返回非 null。
     * - user author → `Messages.fromUser(text = 首段 textPart.text)`。
     * - 其它 author（agent 名）→ `Messages.fromAssistant(...)` + 逐 part 累积 `textParts` + 追加 `functionCalls` / `functionResponses`。
     * - 内容为空的 Event（无 text part、无 tool call/response、无 error）→ 返回 `null`。
     */
    fun fromEvent(event: Event): Message? {
        if (event.author == A2uiGenerationTaskCodec.AUTHOR) {
            @Suppress("UNCHECKED_CAST")
            val result = event.customMetadata?.get(A2uiGenerationTaskCodec.RESULT_KEY) as? Map<String, Any?> ?: return null
            val task = A2uiGenerationTaskCodec.extract(result) ?: return null
            return Messages.fromAssistant(id = event.id, invocationId = event.invocationId,
                author = event.author, timestamp = event.timestamp).copy(functionResponses = listOf(
                FunctionResponse(id = task.callId, name = github.ponyhuang.gimi.domain.a2ui.A2uiToolResult.TOOL_NAME,
                    response = result).toView(),
            ))
        }
        // system 事件用于模型上下文重放，不作为聊天气泡展示。
        if (event.content?.role == "system") return null
        // 错误优先：与 ChatViewModel.applyEvent 的"错误优先"分支对齐。
        val errMsg = event.errorMessage
        if (event.errorCode != null || !errMsg.isNullOrBlank()) {
            return Message(
                id = event.id,
                invocationId = event.invocationId,
                author = "assistant",
                role = MessageRole.Assistant,
                error = errMsg ?: event.errorCode ?: "Unknown error",
                textParts = emptyList(),
                timestamp = event.timestamp,
            )
        }

        val parts = event.content?.parts.orEmpty()
        val calls = event.functionCalls()
        val responses = event.functionResponses()

        if (parts.isEmpty() && calls.isEmpty() && responses.isEmpty()) {
            // 空 Event（turnComplete 标记等）— 不渲染。
            return null
        }

        // ADK 工具确认的选择以 role=user 的 FunctionResponse 回送给 runner。
        // 它不是用户可读的聊天内容；若仍构造 User Message，聊天气泡会因固定内边距
        // 被绘制成没有内容的灰色圆角块。确认协议回执直接忽略。
        // 用户输入工具（get_user_choice / adk_request_input）的回执本身就是工具结果，
        // 必须保留成响应消息，供 chip 按 id 与前面的调用配对成 ✓（与流式路径同规则）。
        if (event.author == "user" &&
            parts.all { it.text.isNullOrEmpty() && it.inlineData == null } &&
            calls.isEmpty() &&
            responses.isNotEmpty()
        ) {
            val protocolResponses = responses.filter {
                it.name in UserInputToolCallNames || it.name == AdkRequestConfirmationToolName
            }
            if (protocolResponses.isEmpty()) {
                return null
            }
            return Messages.fromAssistant(
                id = event.id,
                invocationId = event.invocationId,
                author = event.author,
                timestamp = event.timestamp,
            ).copy(
                functionResponses = protocolResponses.map { it.toView() },
                partial = false,
                turnComplete = true,
            )
        }

        return if (event.author == "user") {
            buildUserMessage(event, parts)
        } else {
            buildAssistantMessage(event, parts, calls, responses)
        }
    }

    /**
     * 把 Session 中所有 events 还原为 `List<Message>`，按 `session.events` 的存储顺序（即 Room DAO 查询顺序），
     * 过滤掉 [fromEvent] 返回 null 的项。
     *
     * **不要** 重新按 `timestamp` 排序：
     * - Room DAO 用 `ORDER BY timestamp ASC, id ASC` 拉取；ties 走 `Event.id`（随机 UUID）。
     * - 如果再 `sortedBy { it.timestamp }`，会丢掉 `id` 那个 tie-breaker，反而引入非确定性。
     *   DAO 查询结果 = append 顺序 = runner emit 顺序 = 用户 streaming 时看到的顺序。
     */
    fun fromSession(session: Session): List<Message> {
        val mapped = session.events.mapNotNull { event ->
            // 损坏的历史记录只影响自身，停止快照的判定也留在同一条记录的容错范围内。
            runCatching {
                fromEvent(event)?.let { message ->
                    message to (event.customMetadata?.get(WebCitationMetadata.STOPPED_REPLY_KEY) as? String)
                }
            }.onFailure { Log.w(TAG, "Skipping unreadable event ${event.id}", it) }.getOrNull()
        }
        val finishedReplies = mapped.asSequence().filter { (message, stoppedInvocation) ->
            stoppedInvocation == null && message.role == MessageRole.Assistant && !message.partial &&
                message.error == null && message.functionCalls.isEmpty() && message.functionResponses.isEmpty() &&
                message.textParts.any { !it.thought && it.text.isNotBlank() }
        }.mapNotNull { (message, _) -> message.invocationId }.toSet()
        return mapped.asSequence()
            .filterNot { (_, stoppedInvocation) -> stoppedInvocation in finishedReplies }
            .map { (message, _) -> message }
            .fold(mutableListOf<Message>()) { messages, message ->
                if (message.author == A2uiGenerationTaskCodec.AUTHOR) {
                    val updated = message.functionResponses.fold(messages.toList()) { current, response -> current.updateA2uiTask(response) }
                    messages.clear()
                    messages.addAll(updated)
                } else messages.add(message)
                messages
            }.interruptA2uiTasks()
    }

    // ── 内部 helper ─────────────────────────────────────────────────────

    private fun buildUserMessage(event: Event, parts: List<Part>): Message {
        // user 消息按现有 Messages.fromUser 构造，textParts 只取首个非空 text（与 ChatViewModel 一致）。
        val firstText = parts.firstNotNullOfOrNull { it.text?.takeIf(String::isNotEmpty) }
            ?: ""
        return Message(
            id = event.id,
            invocationId = event.invocationId,
            author = "user",
            isNativeRealtimeTranscript = event.customMetadata?.get(NATIVE_REALTIME_TRANSCRIPT_METADATA_KEY) == true,
            a2uiInteraction = github.ponyhuang.gimi.domain.a2ui.A2uiInteractionCodec.decode(firstText),
            role = MessageRole.User,
            textParts = if (firstText.isEmpty() || github.ponyhuang.gimi.domain.a2ui.A2uiInteractionCodec.decode(firstText) != null) emptyList() else listOf(textPartFor(event, 0, firstText, thought = false)),
            fileAttachments = parts.mapNotNull { part ->
                part.toFileAttachment()
            },
            partial = false,
            turnComplete = true,
            timestamp = event.timestamp,
        )
    }

    private fun Part.toFileAttachment(): FileAttachment? {
        // per-part 降级：不可表示的附件段只丢弃本段并留日志。绝不能在这里抛异常——
        // loadMessages 的 catch-all 会把整个 session 的历史吞成空列表，
        // 一个坏事件就能让全会话渲染成空白。
        inlineData?.let { blob ->
            val mimeType = blob.mimeType
            val data = blob.data
            if (mimeType == null || data == null) {
                Log.w(TAG, "Dropping inline attachment without mime/payload: ${blob.displayName.orEmpty()}")
                return null
            }
            return runCatching {
                FileAttachment.fromBytes(
                    mimeType = mimeType,
                    data = data,
                    displayName = blob.displayName.orEmpty(),
                )
            }.onFailure {
                Log.w(TAG, "Dropping unrepresentable inline attachment ($mimeType): $it")
            }.getOrNull()
        }
        fileData?.let { file ->
            val mimeType = file.mimeType
            val reference = file.fileUri
            if (mimeType == null || reference == null) {
                Log.w(TAG, "Dropping file attachment without mime/reference: ${file.displayName.orEmpty()}")
                return null
            }
            // 厂商 file 引用（gimi-file://）：按引用附件映射，重放直通 file_id。本地归档
            // 副本不进事件，还原后由仓储层按注册表绑定补回 payloadReference（见
            // enrichVendorAttachments）。
            VendorFileReference.parse(reference)?.let { (vendor, fileId) ->
                return FileAttachment.fromVendorReference(
                    vendor = vendor,
                    fileId = fileId,
                    mimeType = mimeType,
                    displayName = file.displayName.orEmpty(),
                    category = AttachmentCategory.DOCUMENT.takeIf { VendorFileReference.usesDocumentReference(reference) },
                )
            }
            val payload = File(reference.removePrefix("file://"))
            val attachment = runCatching {
                FileAttachment.fromFile(
                    file = payload,
                    mimeType = mimeType,
                    displayName = file.displayName.orEmpty(),
                )
            }.onFailure {
                Log.w(TAG, "Dropping unrepresentable file attachment ($mimeType): $it")
            }.getOrNull() ?: return null
            // 文件缺失时仍映射出带 isMissing 标记的附件，由 UI 渲染占位。
            return if (payload.isFile) attachment else attachment.copy(isMissing = true)
        }
        return null
    }

    private fun buildAssistantMessage(
        event: Event,
        parts: List<Part>,
        calls: List<FunctionCall>,
        responses: List<FunctionResponse>,
    ): Message {
        var working = Messages.fromAssistant(
            id = event.id,
            invocationId = event.invocationId
                ?: event.customMetadata?.get(WebCitationMetadata.STOPPED_REPLY_KEY) as? String,
            author = event.author,
            timestamp = event.timestamp,
        )
        parts.forEach { part ->
            val text = part.text
            if (!text.isNullOrEmpty()) {
                val thought = part.thought == true
                working = appendTextPart(working, event, text, thought)
            }
        }
        val callViews = calls.map { it.toView() }
        val responseViews = responses.map { it.toView() }
        if (callViews.isNotEmpty() || responseViews.isNotEmpty()) {
            working = working.copy(
                functionCalls = working.functionCalls + callViews,
                functionResponses = working.functionResponses + responseViews,
            )
        }
        return working.copy(
            partial = event.partial,
            turnComplete = event.turnComplete,
            webCitations = WebCitationMetadata.decode(event.customMetadata?.get(WebCitationMetadata.KEY)),
        )
    }

    /**
     * 与 adk-web `addTextToParts` 等价：末段 `thought` 标志相同 → 追加；异则新建段。
     *
     * `TextPart.id` 由 `Event.id + ":" + 消息内文本段序号` 派生，确保 reducer 与 repository
     * 共用同一映射：序号取 `message.textParts.size`（消息内文本段只增不减，序号唯一且稳定），
     * 而不是事件内 part 下标 —— 流式增量事件共享同一个 `Event.id`，事件内下标无法区分
     * 思考段与正文段。
     */
    private fun appendTextPart(
        message: Message,
        event: Event,
        text: String,
        thought: Boolean,
    ): Message {
        val parts = message.textParts.toMutableList()
        val last = parts.lastOrNull()
        if (last != null && last.thought == thought) {
            parts[parts.lastIndex] = last.copy(text = last.text + text)
        } else {
            parts += textPartFor(event, parts.size, text, thought)
        }
        return message.copy(textParts = parts)
    }

    private fun textPartFor(event: Event, partOrdinal: Int, text: String, thought: Boolean): TextPart =
        TextPart(
            id = "${event.id}:$partOrdinal",
            text = text,
            thought = thought,
        )

    // ── ADK 类型 → UI 视图 ──────────────────────────────────────────────
    private fun FunctionCall.toView(): FunctionCallView {
        if (name == FunctionCall.REQUEST_CONFIRMATION_FUNCTION_CALL_NAME) {
            val original = args["originalFunctionCall"] as? Map<*, *>
            return FunctionCallView(
                id = id.orEmpty(),
                name = name,
                argsSummary = "",
                confirmationOriginalCallId = original?.get("id") as? String,
                confirmationOriginalToolName = original?.get("name") as? String,
            )
        }
        val argsText = if (args.isEmpty()) "" else args.entries.joinToString(
            prefix = "(",
            postfix = ")",
            separator = ", ",
        ) { (k, v) -> "$k=${summarizeValue(v)}" }
        return FunctionCallView(id = id.orEmpty(), name = name, argsSummary = argsText)
    }

    private fun FunctionResponse.toView(): FunctionResponseView {
        val parsed = parseLocalFileSearchResult(name, response)
        // 与 AdkChatAgentRepository 的流式路径保持同一诊断：历史回放丢轮播时同样可追因。
        if (parsed == null && isLocalFileSearchTool(name)) {
            diagnoseLocalSearchResponse(name, response)
        }
        return FunctionResponseView(
            a2uiTask = if (name == github.ponyhuang.gimi.domain.a2ui.A2uiToolResult.TOOL_NAME) A2uiGenerationTaskCodec.extract(response) else null,
            a2uiDocument = github.ponyhuang.gimi.domain.a2ui.A2uiToolResult.extract(name, response),
            a2uiFailed = name == github.ponyhuang.gimi.domain.a2ui.A2uiToolResult.TOOL_NAME && response["success"] == false,
            id = id.orEmpty(),
            name = name,
            localFileSearchResult = parsed,
            confirmationApproved = if (name == FunctionCall.REQUEST_CONFIRMATION_FUNCTION_CALL_NAME) {
                response["confirmed"] as? Boolean
            } else {
                null
            },
        )
    }

    private const val TAG = "EventMapper"

    // success=false 是工具的预期失败路径（如未授权），降为 Info；形状异常才值得 Warn。
    private fun diagnoseLocalSearchResponse(name: String, response: Map<String, Any?>) {
        val payload = (response["result"] as? Map<*, *>) ?: response
        if (payload["success"] == false) {
            Log.i(TAG, "Local search tool reported failure: tool=$name error=${payload["error"]}")
        } else {
            Log.w(
                TAG,
                "Local search response not renderable: tool=$name " +
                    "resultType=${response["result"]?.let { it::class.java.simpleName }} " +
                    "payloadKeys=${payload.keys}",
            )
        }
    }

    private fun summarizeValue(v: Any?): String = when (v) {
        null -> "null"
        is String -> if (v.length > 16) "\"${v.take(15)}…\"" else "\"$v\""
        is Number, is Boolean -> v.toString()
        is Map<*, *> -> "{…}"
        is List<*> -> "[…]"
        else -> v.toString()
    }
}
