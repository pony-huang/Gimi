package github.ponyhuang.gimi.feature.chat

import github.ponyhuang.gimi.domain.conversation.model.ChatTurn
import github.ponyhuang.gimi.domain.conversation.model.Conversation
import github.ponyhuang.gimi.domain.conversation.model.ConversationToolConfiguration
import github.ponyhuang.gimi.domain.conversation.model.Message
import github.ponyhuang.gimi.domain.conversation.model.MessageRole
import github.ponyhuang.gimi.domain.conversation.model.UserInputKind
import github.ponyhuang.gimi.domain.conversation.model.UserInputRequest
import github.ponyhuang.gimi.domain.modelcatalog.model.CatalogLoadState
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolFunction
import github.ponyhuang.gimi.domain.voice.model.SpeechPlaybackState
import github.ponyhuang.gimi.domain.conversation.runtime.AgentTaskPhase
import github.ponyhuang.gimi.domain.mcp.model.McpServer

/**
 * The current UI state of the chat conversation.
 *
 * 由 [ChatViewModel] 持有并以 `StateFlow<ChatUiState>` 暴露给 UI；Composable
 * 一次 collect 后用字段访问即可获得全部子状态，避免多个 `StateFlow` 各自订阅
 * 造成的重复 collect。所有字段均有默认值，既方便作为 `stateIn` 的初始值，
 * 也方便 `@Preview` 桩与测试 override。
 *
 * @param messages 未损失的原始消息列表，供搜索、朗读和滚动定位等非时间线消费者使用
 * @param listItems 按用户轮次派生的聊天列表展示元素
 * @param expandedActivityGroupIds 用户手动展开的工具活动组 id
 * @param sessionId 当前激活的会话 id；空串表示还没建立会话
 * @param isAgentRunning Agent turn 是否仍在进行（包括思考、流式输出和工具执行）。
 *                       用于显示思考/停止状态并锁定会话级操作。
 * @param conversations 会话列表 — 直接转发自 `ConversationRepository.conversations`，
 *                     仅供 [HistoryDrawer] 渲染。
 * @param isInitializing 当前是否处于会话/历史初始化阶段 — 启动期
 *                     [ChatViewModel.restoreOrCreateSession] 或用户切换会话触发的
 *                     [ChatViewModel.switchSession] 在异步读 Room 期间为 true，
 *                     commit 完成或兜底分支结束置 false。驱动 [ChatRoute] 中
 *                     `AnimatedContent` 的中央 spinner —— 让用户在历史"灌入"前
 *                     看到一个加载态，避免旧内容残留闪烁。
 *
 *                     与 [isAgentRunning] 正交：[isAgentRunning] 描述 Agent turn；
 *                     [isInitializing] 只用于中央 spinner 的可见性。两者各自承担
 *                     一段独立的语义，不要混用。
 */
data class ChatUiState(
    val messages: List<Message> = emptyList(),
    /** 当前会话的渲染模型及首次出现位置，surface 更新不会追加重复卡片。 */
    val a2uiSurfaces: Map<String, androidx.a2ui.model.processor.A2uiSurfaceModel> = emptyMap(),
    val a2uiOwners: Map<String, String> = emptyMap(),
    val a2uiNeteaseLikes: Map<String, Boolean> = emptyMap(),
    val a2uiPendingNeteaseLikes: Set<String> = emptySet(),
    val a2uiChangingVolume: Boolean = false,
    val a2uiChangingFlashlight: Boolean = false,
    val listItems: List<ChatListItem> = emptyList(),
    val expandedActivityGroupIds: Set<String> = emptySet(),
    val sessionId: String = "",
    val isAgentRunning: Boolean = false,
    /** 需要聊天列表滚到末尾的显式请求（例如用户切换会话）。 */
    val scrollToLatestRequest: Long = 0L,
    /**
     * 可恢复的最近失败/中断发送轮；非空时在错误区域显示“重试”。
     * 一旦用户成功发送新消息或完成当前轮，该字段被清空。
     */
    val failedTurn: ChatTurn? = null,
    val conversations: List<Conversation> = emptyList(),
    /** 最近会话搜索、多选及删除状态，由 ViewModel 维护。 */
    val recentConversations: RecentConversationsState = RecentConversationsState(),
    val conversationTaskStatuses: Map<String, ConversationTaskStatus> = emptyMap(),
    val isInitializing: Boolean = false,
    /** 待呈现的一次性提示；Route 呈现后经 [ChatAction.ConsumeNotice] 清除。 */
    val notice: ChatNotice? = null,
    val availableLLMModelSettings: List<ModelServiceInstance> = emptyList(),
    /** Chatbot 模式下用户已启用聊天模型，但协议均不被 Chatbot 支持。 */
    val hasUnsupportedChatbotProtocol: Boolean = false,
    /** 输入框文档草稿的厂商上传状态；键为草稿 reference，见 [ChatFileUploadCoordinator]。 */
    val draftUploadStates: Map<String, DraftUploadState> = emptyMap(),
    val modelCatalogLoadState: CatalogLoadState = CatalogLoadState.Loading,
    val currentModelSelection: ModelSelection? = null,
    val toolConfiguration: ConversationToolConfiguration? = null,
    val availableMcpServers: List<McpServer> = emptyList(),
    val officialToolDescriptors: List<OfficialToolDescriptor> = emptyList(),
    val hasToolConfigurationError: Boolean = false,
    val isSpeechRecognitionAvailable: Boolean = false,
    /** 当前转写请求的后续意图；null 表示没有识别任务，任务由 ViewModel 管理。 */
    val voiceTranscriptionMode: VoiceInputMode? = null,
    val pendingToolConfirmations: List<PendingToolConfirmation> = emptyList(),
    /** Agent 在用户输入类长时运行工具上挂起、等待用户答复的请求（选择/输入卡片数据源）。 */
    val pendingInputRequests: List<UserInputRequest> = emptyList(),
    /** Full access 全局开关：开启后所有需要确认的工具调用自动放行。 */
    val fullAccess: Boolean = false,
    val speechPlaybackState: SpeechPlaybackState = SpeechPlaybackState(),
    /**
     * 自动语音播报全局开关；开启时每轮 assistant 回复完成后自动朗读。
     * 状态由 [github.ponyhuang.gimi.domain.voice.repository.SpeechSettingsRepository] 持久化，
     * 跨会话保持，不随新会话重置。
     */
    val autoSpeakEnabled: Boolean = false,
    /**
     * 设置入口红点：冷启动静默检查发现新版本、用户尚未进入「关于」页查看时为 true。
     * 转发自 `AppUpdateRepository.hasUnseenUpdate`，仅用于在设置图标/抽屉入口上显示提醒点。
     */
    val hasUpdateBadge: Boolean = false,
) {
    /** 会话历史里的厂商 file 引用锁定的厂商模板 ID；null 表示未锁定。 */
    val lockedVendor: String? get() = detectConversationVendorLock(messages)
}

val ChatUiState.pendingToolConfirmation: PendingToolConfirmation?
    get() = pendingToolConfirmations.firstOrNull()

val ChatUiState.pendingInputRequest: UserInputRequest?
    get() = pendingInputRequests.firstOrNull()

/**
 * 输入栏槽位当前应显示的挂起操作（授权 / 选项 / 文本输入），`null` 为正常胶囊。
 * 授权优先于输入请求；多个请求排队时取最先到达的一个。
 */
internal val ChatUiState.pendingComposerAction: PendingComposerAction?
    get() {
        pendingToolConfirmations.firstOrNull()?.let {
            return PendingComposerAction.Confirmation(it)
        }
        val request = pendingInputRequests.firstOrNull() ?: return null
        return when (request.kind) {
            UserInputKind.CHOICE -> PendingComposerAction.Choice(request)
            UserInputKind.FREE_TEXT -> PendingComposerAction.TextInput(request)
        }
    }

sealed interface ConversationTaskStatus {
    data class Running(val phase: AgentTaskPhase) : ConversationTaskStatus
    data class WaitingForConfirmation(val count: Int) : ConversationTaskStatus
    data object WaitingForInput : ConversationTaskStatus
    data object Completed : ConversationTaskStatus
    data object Failed : ConversationTaskStatus
}

fun ChatUiState.getCurrentUserMessage(): Message? =
    messages.firstOrNull()?.takeIf { message -> message.role == MessageRole.User }

/**
 * A user-selectable official tool exposed by its source model service. The
 * function list is loaded lazily by [ChatViewModel] when the user opens the
 * sub-page; [OfficialToolDescriptor.functions] stays empty while loading.
 */
data class OfficialToolDescriptor(
    val id: String,
    val sourceServiceId: String = "",
    val sourceServiceName: String = "",
    val functions: List<OfficialToolFunction> = emptyList(),
    val isLoadingFunctions: Boolean = false,
    val loadError: String? = null,
)

/** 会话厂商锁定派生；无状态用例，UiState 派生属性共享同一实例。 */
private val detectConversationVendorLock =
    github.ponyhuang.gimi.domain.conversation.usecase.DetectConversationVendorLockUseCase()
