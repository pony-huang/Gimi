package github.ponyhuang.gimi.feature.modelsettings.defaults

import github.ponyhuang.gimi.domain.voice.model.CustomVoice
import github.ponyhuang.gimi.domain.voice.model.CustomVoiceScope
import github.ponyhuang.gimi.domain.voice.model.TtsVoice
import kotlinx.serialization.Serializable

/**
 * 默认模型设置中进入音色选择页面的能力目标。
 */
@Serializable
enum class DefaultVoiceTarget {
    /** 语音合成（TTS）默认音色。 */
    Tts,
}

/**
 * 默认模型音色管理与选择页状态。
 *
 * @property target 当前管理的音色目标（TTS 或 Realtime）。
 * @property scope 当前模型绑定的「厂商 + 具体模型」作用域；未配置有效模型时为 null。
 * @property serviceTemplateId 当前模型所属厂商模板标识，用于在列表行左侧渲染厂商品牌图标。
 * @property boundModelLabel 顶部展示的模型归属说明（如 `OpenAI · gpt-4o-mini-tts`）。
 * @property selectedVoiceId 当前显式选中的音色 ID；为 null（Realtime 跟随默认）或空串（无内置音色时的 TTS 默认）表示跟随系统/服务商默认。
 * @property defaultVoiceId 当前模型的内置/服务商默认音色 ID，删除激活中的自定义音色时用于回退。
 * @property defaultVoiceName 当前模型默认音色的展示名，用于默认选项副标题说明。
 * @property showSystemDefaultOption 是否单独展示「系统 / 服务商默认」选项行（Realtime 模式或无内置音色表时展示）。
 * @property customVoices 当前厂商+模型下保存的自定义音色列表。
 * @property builtInVoices 当前厂商+模型可用的内置音色列表。
 * @property isLoading 内置音色列表是否仍在异步加载。
 * @property isAddDialogOpen 新增自定义音色弹窗是否打开。
 * @property confirmDelete 待二次确认删除的自定义音色；null 表示未打开确认弹窗。
 * @property isMutationBlocked 前台 Agent 任务运行中时禁止改动配置。
 * @property notice 待 Route 呈现并消费的一次性反馈通知。
 */
data class DefaultVoicePickerUiState(
    val target: DefaultVoiceTarget = DefaultVoiceTarget.Tts,
    val scope: CustomVoiceScope? = null,
    val serviceTemplateId: String = "",
    val boundModelLabel: String = "",
    val selectedVoiceId: String? = null,
    val defaultVoiceId: String = "",
    val defaultVoiceName: String = "",
    val showSystemDefaultOption: Boolean = false,
    val customVoices: List<CustomVoice> = emptyList(),
    val builtInVoices: List<TtsVoice> = emptyList(),
    val isLoading: Boolean = false,
    val isAddDialogOpen: Boolean = false,
    val confirmDelete: CustomVoice? = null,
    val isMutationBlocked: Boolean = false,
    val notice: DefaultModelSettingsNotice? = null,
) {
    /** 当前是否处于「系统 / 服务商默认」选中态。 */
    val isSystemDefaultSelected: Boolean
        get() = selectedVoiceId.isNullOrBlank()
}

/**
 * 默认模型音色管理与选择页的用户意图动作。
 */
sealed interface DefaultVoicePickerAction {
    /** 选中「系统 / 服务商默认」音色。 */
    data object SelectSystemDefault : DefaultVoicePickerAction

    /**
     * 选中指定音色 ID（内置或自定义）。
     *
     * @property voiceId 选中的音色标识。
     */
    data class SelectVoice(val voiceId: String) : DefaultVoicePickerAction

    /** 打开顶部栏触发的新增自定义音色弹窗。 */
    data object OpenAddDialog : DefaultVoicePickerAction

    /** 关闭新增自定义音色弹窗。 */
    data object DismissAddDialog : DefaultVoicePickerAction

    /**
     * 确认保存新建的自定义音色（不做去重校验，按用户输入保存）。
     *
     * @property voiceId 必填音色 ID。
     * @property displayName 选填显示名称；留空时回退展示 [voiceId]。
     */
    data class ConfirmAdd(
        val voiceId: String,
        val displayName: String,
    ) : DefaultVoicePickerAction

    /**
     * 请求删除单条自定义音色记录。
     *
     * @property uid 目标自定义音色的唯一记录 ID。
     */
    data class RequestDelete(val uid: String) : DefaultVoicePickerAction

    /** 取消删除确认弹窗。 */
    data object DismissDelete : DefaultVoicePickerAction

    /** 确认删除自定义音色；若该音色正处于选中态，自动将默认配置回退为系统/服务商默认。 */
    data object ConfirmDelete : DefaultVoicePickerAction

    /** 消费一次性 Toast 通知。 */
    data object ConsumeNotice : DefaultVoicePickerAction
}
