package github.ponyhuang.gimi.domain.voice.model

import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance

/**
 * 自定义音色绑定的「厂商 + 具体模型」作用域。
 *
 * 内置模板服务以 `templateId` 作为 [vendor]；无模板的自建兼容服务缺乏跨实例统一的厂商标识，
 * 以 `instance:<instanceId>` 隔离，避免不同自建端点的同名模型互相污染。
 *
 * @property vendor 厂商标识（服务模板 ID，或自建服务的 `instance:<instanceId>`）。
 * @property modelId 具体模型 ID（如 TTS 模型或 Realtime 模型 ID）。
 */
data class CustomVoiceScope(
    val vendor: String,
    val modelId: String,
)

/**
 * 用户为特定「厂商 + 具体模型」添加的自定义音色记录。
 *
 * 允许同一作用域下保存相同 [voiceId] 的多条记录（不做去重校验），因此由独立的 [uid] 唯一标识单条配置项。
 *
 * @property uid 条目唯一标识，用于列表键与精确删除，不传给厂商接口。
 * @property scope 绑定的厂商与具体模型。
 * @property voiceId 实际传给语音合成或实时会话接口的音色 ID（必填，按用户输入原样保存）。
 * @property displayName 可选显示名称；留空时界面回退展示 [voiceId]。
 */
data class CustomVoice(
    val uid: String,
    val scope: CustomVoiceScope,
    val voiceId: String,
    val displayName: String = "",
) {
    /** 界面优先展示的名称：[displayName] 非空时取它，否则回退为 [voiceId]。 */
    val effectiveName: String
        get() = displayName.ifBlank { voiceId }
}

/**
 * 解析模型选择对应的「厂商 + 具体模型」自定义音色作用域。
 *
 * 内置服务商取 `templateId` 作为厂商标识，同一厂商不同账号实例可复用同一模型的自定义音色；
 * 无模板的自建兼容服务缺乏跨实例统一的厂商标识，退化为 `instance:<instanceId>` 隔离。
 */
fun List<ModelServiceInstance>.resolveCustomVoiceScope(selection: ModelSelection?): CustomVoiceScope? {
    if (selection == null || selection.modelId.isBlank()) return null
    val instance = firstOrNull { it.id == selection.instanceId } ?: return null
    val vendor = instance.templateId?.takeIf(String::isNotBlank) ?: "instance:${instance.id}"
    return CustomVoiceScope(vendor = vendor, modelId = selection.modelId)
}

/**
 * 转换为选择器通用的 [TtsVoice] 展示模型，归入 [VoiceCategory.Custom] 分组。
 * 显示名称非空且不同于音色 ID 时，将原始音色 ID 放入描述字段供副标题与检索使用。
 */
fun CustomVoice.toTtsVoice(): TtsVoice = TtsVoice(
    id = voiceId,
    name = effectiveName,
    language = null,
    gender = null,
    description = voiceId.takeIf { displayName.isNotBlank() && displayName != voiceId },
    category = VoiceCategory.Custom,
)
