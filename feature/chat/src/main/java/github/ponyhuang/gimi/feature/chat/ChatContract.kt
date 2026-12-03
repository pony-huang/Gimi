package github.ponyhuang.gimi.feature.chat

import github.ponyhuang.gimi.domain.conversation.model.ReasoningEffort
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.voice.repository.VoiceFailure

/**
 * 聊天页用户意图契约 — [ChatViewModel] 全部"发后即忘"的用户操作都经
 * [ChatViewModel.onAction] 进入，ViewModel 内部按 action 分发到现有逻辑。
 *
 * 返回值式 API 不完全走 action 语义：
 * - `send(text, attachments, onResult)`：异步接管回执驱动草稿清理；所有发送使用同一入口；
 * - `transcribeVoice(pcm16, mode, draft, onResult)`：ViewModel 管理转写并回传草稿快照；
 * - `partChannelFor(partId)`：渲染期同步查询流式文本增量 channel。
 */
sealed interface ChatAction {
    /** 输入栏卸载或切换上下文时取消听写，禁止迟到结果回写或自动发送。 */
    data object CancelVoiceTranscription : ChatAction

    /** 交给 SDK 恢复最近失败轮次。 */
    data object RetryFailedTurn : ChatAction

    /** 按已归档输入原位重试卡片，不重放业务操作。 */
    data class RetryA2ui(val callId: String) : ChatAction

    /** 返回/恢复聊天页；若当前会话在后台仍在生成，重新播种流式 channel 并刷新 UI。 */
    data object ResumeChat : ChatAction

    /** 用户主动中断当前 turn（点击 composer 上的停止按钮）。 */
    data object StopStreaming : ChatAction

    /** 播放 / 停止某条消息的语音朗读。 */
    data class ToggleSpeechPlayback(val messageId: String, val markdown: String) : ChatAction

    /** 切换自动语音播报全局开关（持久化，跨会话保持）。 */
    data object ToggleAutoSpeak : ChatAction

    /** 切换一个 assistant 轮次内工具活动组的展开状态。 */
    data class ToggleTimeline(val groupId: String) : ChatAction

    /** 把用户对挂起工具调用的确认 / 拒绝决定送回 runner。 */
    data class RespondToToolConfirmation(
        val confirmed: Boolean,
        /** 为 true 时把该工具记入全局「总是允许」白名单，之后不再询问。 */
        val alwaysAllow: Boolean = false,
    ) : ChatAction

    /** 把用户对挂起输入请求（选项选择 / 自由文本）的答复送回 runner。 */
    data class RespondToInputRequest(
        val callId: String,
        val value: String,
    ) : ChatAction

    /** 切换 Full access：开启后所有需要确认的工具调用自动放行（全局持久化）。 */
    data class SetFullAccess(val enabled: Boolean) : ChatAction

    /** 启动期会话恢复：恢复上次会话 / 最近会话 / 新建空会话。 */
    data object RestoreOrCreateSession : ChatAction

    /** 开始一个全新的会话。 */
    data object NewConversation : ChatAction

    /** 切换到指定会话。 */
    data class SwitchSession(val sessionId: String) : ChatAction

    /** 触发一次会话列表刷新。 */
    data object RefreshConversations : ChatAction

    /** 删除指定会话（当前激活或进行中的会话会被拒绝并提示）。 */
    data class DeleteConversation(val sessionId: String) : ChatAction

    /** 删除一条已上传的厂商文件；成功后本地注册表记录由网关同步移除。 */
    data class DeleteUploadedFile(
        val entry: github.ponyhuang.gimi.domain.conversation.repository.UploadedFileEntry,
    ) : ChatAction

    /** 最近会话面板的搜索、多选及删除操作。 */
    data class RecentConversations(val action: RecentConversationsAction) : ChatAction

    /** 为当前会话选择聊天模型。 */
    data class SelectModel(val selection: ModelSelection) : ChatAction

    /** 开关当前会话的思考模式；关闭时保留原有推理强度。 */
    data class SetThinkingEnabled(val enabled: Boolean) : ChatAction

    /** 选择当前会话的推理强度并启用思考模式。 */
    data class SetReasoningEffort(val effort: ReasoningEffort) : ChatAction

    /** 启用 / 停用某个 MCP server。 */
    data class SetMcpServerEnabled(val serverId: String, val enabled: Boolean) : ChatAction

    /** 启用 / 停用某个官方工具的单个函数。 */
    data class SetOfficialFunctionEnabled(
        val toolId: String,
        val functionId: String,
        val enabled: Boolean,
        val supportedFunctionIds: Set<String>,
    ) : ChatAction

    /** 触发指定官方工具的函数列表异步加载（已加载的只做 marker 展开）。 */
    data class LoadOfficialToolFunctions(val toolId: String) : ChatAction

    /** 用户关闭工具配置保存失败的提示。 */
    data object ClearToolConfigurationError : ChatAction
    /** 确认一次性提示已呈现，清空 ChatUiState.notice。 */
    data object ConsumeNotice : ChatAction
}

/**
 * 聊天页命令式副作用（打开外部 URL 等），由 Route 经 [ChatViewModel.effects] 通道消费；
 * Android 副作用（Toast / 导航 / 权限）只发生在 Route。
 *
 * 一次性提示（[ChatNotice]）不以事件流承载，改由 [github.ponyhuang.gimi.feature.chat.ChatUiState.notice]
 * 状态字段传递，呈现后由 Route 消费清除；本通道只保留无法用状态表达的系统跳转命令。
 */
sealed interface ChatEffect {
    /** 目录中的 openUrl 交给 Route 执行平台副作用。 */
    data class OpenA2uiUrl(val url: String) : ChatEffect
}

/**
 * 一次性用户提示。对象型 notice 由 Route 映射到 string resource；
 * [Message] 携带上游（语音播放、附件校验等）给出的动态文本。
 */
sealed interface ChatNotice {
    /** 网易云收藏操作未获成功确认，界面保留原状态。 */
    data object A2uiMusicLikeFailed : ChatNotice

    /** 系统未确认设备控件请求的状态。 */
    data object A2uiDeviceChangeFailed : ChatNotice

    data object ConfigureChatModel : ChatNotice
    /** 当前会话已经是新会话，无需重复创建。 */
    data object AlreadyNewConversation : ChatNotice
    data object ModelSwitchBlocked : ChatNotice
    data object ParallelTaskLimitReached : ChatNotice
    data object CurrentConversationBusy : ChatNotice
    data object ActiveConversationDeleteBlocked : ChatNotice

    /** 目标会话正是当前正在使用的会话，不能删除。 */
    data object CurrentConversationDeleteProtected : ChatNotice

    /** 有会话删除失败，保留选择以便重试。 */
    data object ConversationDeleteFailed : ChatNotice

    /** 一次发送混入了多种类型的附件。 */
    data object MixedAttachmentCategories : ChatNotice

    /** 附件校验时当前聊天模型已不可用。 */
    data object ChatModelUnavailable : ChatNotice

    /** 当前模型不具备该附件类别（图片 / 音频 / 文档）的输入能力。 */
    data object AttachmentCategoryUnsupported : ChatNotice

    /** 附件的 MIME 类型不受支持或单文件超过模型上限。 */
    data class AttachmentUnsupportedOrTooLarge(val displayName: String) : ChatNotice

    /** 附件已上传到其他厂商的文件服务，无法随当前厂商的模型发送。 */
    data class AttachmentVendorMismatch(val displayName: String) : ChatNotice

    /** 文档附件合计大小超过单次请求上限。 */
    data object DocumentTotalSizeLimitExceeded : ChatNotice
    /** 当前模型可随单轮消息发送的文档数量上限。 */
    data class DocumentCountLimitExceeded(val limit: Int) : ChatNotice

    /** 已上传厂商文件删除失败；本地条目保留，用户可重试。 */
    data object UploadedFileDeleteFailed : ChatNotice

    /** 「上传的文件」强制刷新失败；本地列表保持不动，用户可重试。 */
    data object UploadedFilesRefreshFailed : ChatNotice

    /** 「上传的文件」强制刷新成功。 */
    data object UploadedFilesRefreshed : ChatNotice

    /** 已上传厂商文件删除成功。 */
    data object UploadedFileDeleted : ChatNotice

    /** 会话勾选的 MCP 服务器连接失败，本轮已跳过。 */
    data class McpServerSkipped(val serverName: String) : ChatNotice

    /** 已配置的远程 A2A agent 连接失败，本轮已跳过。 */
    data class RemoteAgentSkipped(val agentName: String) : ChatNotice

    /** Mem0 记忆搜索失败，本轮继续但不注入云记忆。 */
    data object MemorySearchFailed : ChatNotice

    /** Mem0 会话写入失败，本轮回答仍然保留。 */
    data object MemoryWriteFailed : ChatNotice

    /**
     * 语音能力调用失败。
     *
     * 携带失败分类而不是原始错误文本：文案由 Route 按分类本地化，
     * 同一类失败在合成与识别入口显示同一套措辞。
     */
    data class VoiceFailed(val failure: VoiceFailure) : ChatNotice

    /** 上游（语音播放等）给出的动态文本，不经资源映射。 */
    data class Message(val text: String) : ChatNotice
}
