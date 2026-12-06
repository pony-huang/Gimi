package github.ponyhuang.gimi.feature.chat

import github.ponyhuang.gimi.domain.modelcatalog.model.OPENAI_CHATBOT_SEARCH_MODEL
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import github.ponyhuang.gimi.domain.conversation.model.ConversationToolConfiguration
import github.ponyhuang.gimi.domain.conversation.model.ReasoningEffort
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.modelcatalog.model.CatalogLoadState
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.Model
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceConnection
import github.ponyhuang.gimi.ui.settings.llmmodel.LLMModelServiceIcon
import github.ponyhuang.gimi.ui.theme.GimiTheme

/**
 * 聊天输入栏中的当前模型显示与切换组件。
 *
 * - [ModelStatusDisplay]：常驻显示当前激活模型名称，带 sparkles 图标 alpha 脉动微动效；
 *                       `modelName == null` 时显示空态文字（无动效、无 caret）。
 * - 点击 pill 后打开 [ChatModelPickerSheet] 列出所有已启用服务下的模型；
 *   点击行即提交（不重置当前会话）。
 * - [ModelTitleAndPicker]：解析宿主传入的模型列表，并持有抽屉的显示状态。
 */

/**
 * 一行模型选项，携带模型及所属实例、连接，用于展示副标题和构造 [ModelSelection]。
 */
data class EnabledModelRow(
    val instance: ModelServiceInstance,
    val connection: ServiceConnection,
    val model: Model,
)

/**
 * 输入栏中显示当前激活模型名称、思考强度标签、服务品牌图标和下拉箭头。
 *
 * - 素色 chip：无底色，仅品牌图标 + 模型名 + 强度标签 + caret。
 * - 仅对左侧品牌图标做 1.4s 周期的 alpha 反向循环（0.55 ↔ 1.0），文字本身不动，
 *   避免触发布局抖动与文字偏移。
 * - `modelName == null`（没有任何已启用服务）时跳过动效与 caret，文字改用 error 色。
 *
 * @param modelName 当前应显示的模型名；`null` 时进入"未选择模型"空态。
 * @param effortLabel 当前思考强度标签（如"低"）；null 表示思考关闭或不展示。
 * @param onClick 整行点击回调；加载态传入 `null` 时禁用点击。
 */
@Composable
fun ModelStatusDisplay(
    modelName: String?,
    serviceId: String?,
    emptyText: String,
    isLoading: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    effortLabel: String? = null,
) {
    val isActive = modelName != null
    val infinite = rememberInfiniteTransition(label = "active-model")
    val iconAlpha by infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "iconAlpha",
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .heightIn(min = 34.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        if (isActive) {
            LLMModelServiceIcon(
                serviceId = serviceId.orEmpty(),
                modifier = Modifier
                    .size(20.dp)
                    .alpha(iconAlpha),
                contentPadding = 3.dp,
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = modelName ?: emptyText,
            modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
            color = when {
                isActive -> MaterialTheme.colorScheme.onSurface
                isLoading -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (isActive && effortLabel != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = effortLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        if (isActive) {
            Spacer(Modifier.width(3.dp))
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = stringResource(R.string.chat_model_picker_change),
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 输入栏中的模型入口及底部选择抽屉。
 *
 * 点击标题 → 打开模型选择底部抽屉（一级厂商、二级模型+思考强度）；选中行：
 * 1. 写入当前模型选择；
 * 2. 保持抽屉打开，按新模型的支持情况更新思考强度控件，直到用户手动关闭；
 * 3. [ChatViewModel.selectModel] 持久化当前会话的选择并重建后续消息使用的 agent。
 *
 * @param isAgentRunning 当前 Agent turn 是否仍在进行。
 * @param toolConfiguration 当前会话工具配置；用于 chip 的思考强度标签与二级页滑杆。
 * @param reasoningEnabled 思考强度控件是否可交互（会话运行中禁用）。
 * @param onPickerVisibilityChange 模型选择抽屉显示状态变化回调。
 * @param modifier 修饰符，透传给模型入口的根 `Box`。
 */
@Composable
fun ModelTitleAndPicker(
    instances: List<ModelServiceInstance>,
    currentSelection: ModelSelection?,
    loadState: CatalogLoadState,
    isAgentRunning: Boolean,
    onConfigureModels: () -> Unit,
    onSelectModel: (ModelSelection) -> Unit,
    onModelSwitchBlocked: () -> Unit,
    onPickerVisibilityChange: (Boolean) -> Unit = { },
    modifier: Modifier = Modifier,
    toolConfiguration: ConversationToolConfiguration? = null,
    reasoningEnabled: Boolean = true,
    onReasoningEffortChange: (ReasoningEffort) -> Unit = { _ -> },
    onThinkingEnabledChange: (Boolean) -> Unit = { },
    /** 会话因包含厂商 file 引用附件而锁定的厂商模板 ID；null 表示未锁定。 */
    lockedVendor: String? = null,
    modelSwitchCreatesNewSession: Boolean = false,
    indicateAlwaysOnSearch: Boolean = false,
    hasUnsupportedProtocol: Boolean = false,
) {
    // 解析后用于 TopAppBar 中央显示的模型。显式选择命中走 resolveSelection，
    // 否则回退到"第一个启用实例 → 对话连接 → 第一个模型"。两个都没有则 null（空态）。
    val displayedModel: EnabledModelRow? = remember(instances, currentSelection, indicateAlwaysOnSearch) {
        instances.resolveSelection(currentSelection) ?: instances.asSequence()
            .filter { it.isConfiguredForChat() }
            .flatMap { instance -> instance.chatRows() }
            .firstOrNull { row ->
                !indicateAlwaysOnSearch || row.instance.templateId != "openai" || row.model.id != OPENAI_CHATBOT_SEARCH_MODEL
            }
    }
    val displayedModelName = displayedModel?.model?.name
    // 若会话没有显式选择或选择已失效，选择器应与标题/runner 的回退结果一致，
    // 使用户看到当前正在使用的模型已被勾选。
    val effectiveSelection: ModelSelection? = remember(instances, currentSelection, displayedModel, indicateAlwaysOnSearch) {
        if (instances.resolveSelection(currentSelection) != null) {
            currentSelection
        } else {
            if (indicateAlwaysOnSearch) displayedModel?.let {
                ModelSelection(it.instance.id, it.connection.id, it.model.id)
            } else instances.firstConfiguredChatSelection()
        }
    }
    // 抽屉候选：所有已启用且已配置实例下的普通聊天模型。
    val enabledModels: List<EnabledModelRow> = remember(instances) {
        instances.filter { it.isConfiguredForChat() }.flatMap { instance ->
            instance.chatRows()
        }
    }
    var showModelPicker by remember { mutableStateOf(false) }
    // OpenAI Chat Completions 协议不支持推理强度；未解析出模型时按不支持处理。
    val reasoningSupported = displayedModel?.connection?.protocol != ApiProtocol.OpenaiChatcompletions
    // chip 上的思考强度标签：思考开启且当前协议支持时显示档位名，否则省略。
    // 会话里留存的档位在切到不支持协议的模型后不再展示，切回后原样恢复。
    val effortLabel = if (indicateAlwaysOnSearch && displayedModel?.instance?.templateId == "openai" &&
        displayedModel.model.id == OPENAI_CHATBOT_SEARCH_MODEL
    ) stringResource(R.string.chat_model_always_search) else toolConfiguration?.let {
        if (it.thinkingEnabled && reasoningSupported) reasoningEffortLabel(it.reasoningEffort) else null
    }

    // 模型选择器由宿主决定可用宽度；输入框内保持左对齐并在窄屏省略长名称。
    Box(
        modifier = modifier,
        contentAlignment = Alignment.CenterStart,
    ) {
        ModelStatusDisplay(
            modelName = displayedModelName,
            // 品牌图标按厂商模板映射；实例 ID 不能用于查图标。
            serviceId = displayedModel?.instance?.templateId,
            emptyText = when (loadState) {
                CatalogLoadState.Loading -> stringResource(R.string.chat_model_loading)
                CatalogLoadState.Ready -> if (hasUnsupportedProtocol) {
                    stringResource(R.string.chatbot_model_empty_unsupported_protocol)
                } else {
                    stringResource(R.string.chat_model_empty_configure)
                }
                is CatalogLoadState.Failed -> stringResource(R.string.chat_model_load_failed)
            },
            isLoading = loadState == CatalogLoadState.Loading,
            effortLabel = effortLabel,
            onClick = when {
                loadState == CatalogLoadState.Loading -> null
                displayedModelName == null && enabledModels.isEmpty() -> onConfigureModels
                else -> {
                    {
                        if (isAgentRunning) {
                            onModelSwitchBlocked()
                        } else {
                            showModelPicker = true
                            onPickerVisibilityChange(true)
                        }
                    }
                }
            },
        )
    }

    // 模型软切换：只改变后续消息使用的模型，不重置当前会话。
    if (showModelPicker) {
        ChatModelPickerSheet(
            options = enabledModels,
            selection = effectiveSelection,
            onPick = { row ->
                onSelectModel(
                    ModelSelection(
                        instanceId = row.instance.id,
                        connectionId = row.connection.id,
                        modelId = row.model.id,
                    )
                )
            },
            onDismiss = {
                showModelPicker = false
                onPickerVisibilityChange(false)
            },
            toolConfiguration = toolConfiguration,
            reasoningSupported = reasoningSupported,
            reasoningEnabled = reasoningEnabled,
            onReasoningEffortChange = onReasoningEffortChange,
            onThinkingEnabledChange = onThinkingEnabledChange,
            lockedVendor = lockedVendor,
            modelSwitchCreatesNewSession = modelSwitchCreatesNewSession,
            hasUnsupportedProtocol = hasUnsupportedProtocol,
        )
    }
}

private fun List<ModelServiceInstance>.resolveSelection(selection: ModelSelection?): EnabledModelRow? {
    if (selection == null) return null
    val instance = firstOrNull {
        it.id == selection.instanceId && it.isConfiguredForChat()
    } ?: return null
    val connection = instance.connection(selection.connectionId) ?: return null
    val model = connection.models.firstOrNull {
        it.id == selection.modelId && it.isChatModel()
    } ?: return null
    return EnabledModelRow(instance, connection, model)
}

private fun List<ModelServiceInstance>.firstConfiguredChatSelection(): ModelSelection? {
    return asSequence()
        .filter { it.isConfiguredForChat() }
        .mapNotNull { instance ->
            instance.conversationConnection?.let { connection ->
                val model = connection.models.firstOrNull { it.isChatModel() } ?: return@mapNotNull null
                ModelSelection(
                    instanceId = instance.id,
                    connectionId = connection.id,
                    modelId = model.id,
                )
            }
        }
        .firstOrNull()
}

/** 实例可服务聊天：启用、对话连接凭据可解析且已选模型中存在可对话模型。 */
internal fun ModelServiceInstance.isConfiguredForChat(): Boolean {
    if (!isEnabled) return false
    val connection = conversationConnection ?: return false
    if (effectiveApiKey(connection).isBlank()) return false
    return connection.models.any(Model::isChatModel)
}

/** 对话连接内可对话模型的选项行；聊天选择器与回退解析共用。 */
internal fun ModelServiceInstance.chatRows(): List<EnabledModelRow> {
    val connection = conversationConnection ?: return emptyList()
    return connection.models
        .sortedBy { it.id }.sortedBy { it.name }
        .filter { it.isChatModel() }
        .map { model -> EnabledModelRow(this, connection, model) }
}

// 远端拉取的模型不会带语音能力标记（OpenAiCompatibleModelServiceGateway 只取 id），
// 这里额外按 id/name 中的 "tts" 关键字兜底过滤，避免语音合成模型混入聊天候选。
internal fun Model.isChatModel(): Boolean =
    ModelCapability.LLM in capabilities && !id.contains("tts", ignoreCase = true) &&
            !name.contains("tts", ignoreCase = true)

internal fun previewModelInstances(): List<ModelServiceInstance> = listOf(
    previewInstance(
        id = "instance-openai",
        name = "OpenAI",
        templateId = "openai",
        models = listOf(
            Model(id = "gpt-4o", name = "GPT-4o"),
            Model(id = "gpt-4o-mini", name = "GPT-4o mini"),
        ),
    ),
    previewInstance(
        id = "instance-deepseek",
        name = "DeepSeek",
        templateId = "deepseek",
        models = listOf(Model(id = "deepseekv4-flash", name = "deepseekv4-flash")),
    ),
)

/** 预览实例 fixture：仅一条对话连接。 */
internal fun previewInstance(
    id: String,
    name: String,
    templateId: String?,
    models: List<Model>,
    protocol: ApiProtocol = ApiProtocol.OpenaiChatcompletions,
): ModelServiceInstance = ModelServiceInstance(
    id = id,
    name = name,
    templateId = templateId,
    isEnabled = true,
    isOfficialToolsEnabled = true,
    sharedApiKey = "sk-preview",
    connections = listOf(
        ServiceConnection(
            id = "$id-conversation",
            capability = ServiceCapability.Conversation,
            protocol = protocol,
            endpoint = "https://api.example.com/v1",
            models = models,
        ),
    ),
)

@Preview(showBackground = true)
@Composable
private fun ModelStatusDisplayActivePreview() {
    GimiTheme {
        ModelStatusDisplay(
            modelName = "GPT-4o",
            serviceId = "openai",
            emptyText = "未选择模型",
            isLoading = false,
            onClick = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ModelStatusDisplayEmptyPreview() {
    GimiTheme {
        ModelStatusDisplay(
            modelName = null,
            serviceId = null,
            emptyText = "未选择模型",
            isLoading = false,
            onClick = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ModelTitleAndPickerPreview() {
    GimiTheme {
        ModelTitleAndPicker(
            instances = previewModelInstances(),
            currentSelection = ModelSelection(
                instanceId = "instance-openai",
                connectionId = "instance-openai-conversation",
                modelId = "gpt-4o",
            ),
            loadState = CatalogLoadState.Ready,
            isAgentRunning = false,
            onConfigureModels = {},
            onSelectModel = {},
            onModelSwitchBlocked = {},
        )
    }
}

/** Anthropic 协议实例 fixture：思考强度档位在支持协议下应正常显示。 */
private fun previewAnthropicModelInstances(): List<ModelServiceInstance> = listOf(
    previewInstance(
        id = "instance-anthropic",
        name = "Anthropic",
        templateId = "anthropic",
        protocol = ApiProtocol.Anthropic,
        models = listOf(Model(id = "claude-sonnet", name = "Claude Sonnet")),
    ),
)

@Preview(name = "chip · 思考开启且协议支持", showBackground = true)
@Composable
private fun ModelTitleAndPickerEffortVisiblePreview() {
    GimiTheme {
        ModelTitleAndPicker(
            instances = previewAnthropicModelInstances(),
            currentSelection = ModelSelection(
                instanceId = "instance-anthropic",
                connectionId = "instance-anthropic-conversation",
                modelId = "claude-sonnet",
            ),
            loadState = CatalogLoadState.Ready,
            isAgentRunning = false,
            onConfigureModels = {},
            onSelectModel = {},
            onModelSwitchBlocked = {},
            toolConfiguration = ConversationToolConfiguration(
                thinkingEnabled = true,
                reasoningEffort = ReasoningEffort.LOW,
            ),
        )
    }
}

@Preview(name = "chip · ChatCompletions 隐藏思考强度", showBackground = true)
@Composable
private fun ModelTitleAndPickerEffortHiddenPreview() {
    GimiTheme {
        ModelTitleAndPicker(
            instances = previewModelInstances(),
            currentSelection = ModelSelection(
                instanceId = "instance-deepseek",
                connectionId = "instance-deepseek-conversation",
                modelId = "deepseekv4-flash",
            ),
            loadState = CatalogLoadState.Ready,
            isAgentRunning = false,
            onConfigureModels = {},
            onSelectModel = {},
            onModelSwitchBlocked = {},
            toolConfiguration = ConversationToolConfiguration(
                thinkingEnabled = true,
                reasoningEffort = ReasoningEffort.LOW,
            ),
        )
    }
}
