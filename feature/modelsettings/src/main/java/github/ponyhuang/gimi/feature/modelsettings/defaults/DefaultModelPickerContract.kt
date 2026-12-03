package github.ponyhuang.gimi.feature.modelsettings.defaults

import github.ponyhuang.gimi.domain.modelcatalog.model.DefaultModelRole
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection

/**
 * 默认模型选择全屏子页面状态。
 *
 * @property role 当前正在配置的默认模型用途（默认对话、快速响应、语音识别、语音合成或 Realtime）。
 * @property rows 当前用途的候选模型列表（已按能力分组排序）。
 * @property currentSelection 当前已选中的模型；null 表示未配置。
 * @property isMutationBlocked 前台 Agent 任务运行中时禁止修改配置。
 * @property notice 待 Route 呈现并消费的一次性反馈通知。
 */
data class DefaultModelPickerUiState(
    val role: DefaultModelRole = DefaultModelRole.Assistant,
    val rows: List<SelectableModelRow> = emptyList(),
    val currentSelection: ModelSelection? = null,
    val isMutationBlocked: Boolean = false,
    val notice: DefaultModelSettingsNotice? = null,
)

/**
 * 默认模型选择全屏子页面的用户意图动作。
 */
sealed interface DefaultModelPickerAction {
    /**
     * 选中指定候选模型。
     *
     * @property selection 选中的模型标识。
     */
    data class SelectModel(val selection: ModelSelection) : DefaultModelPickerAction

    /** 消费一次性 Toast 通知。 */
    data object ConsumeNotice : DefaultModelPickerAction
}
