package github.ponyhuang.gimi.feature.modelsettings.defaults

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import github.ponyhuang.gimi.domain.conversation.runtime.AgentMutationResult
import github.ponyhuang.gimi.domain.conversation.runtime.isBusy
import github.ponyhuang.gimi.domain.conversation.usecase.RunWhenAgentIdleUseCase
import github.ponyhuang.gimi.domain.modelcatalog.model.DefaultModelRole
import github.ponyhuang.gimi.domain.modelcatalog.model.DefaultModelSettings
import github.ponyhuang.gimi.domain.modelcatalog.model.Model
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance
import github.ponyhuang.gimi.domain.modelcatalog.model.isRecognition
import github.ponyhuang.gimi.domain.modelcatalog.model.recognitionCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.resolveConnection
import github.ponyhuang.gimi.domain.modelcatalog.usecase.ObserveDefaultModelSettingsUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.UpdateDefaultModelSettingsUseCase
import github.ponyhuang.gimi.domain.voice.repository.VoiceCapabilityResolver
import github.ponyhuang.gimi.feature.modelsettings.R
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 默认模型选择全屏子页面 ViewModel：按用途筛选候选模型并提交选择。
 * 模型选择仅支持挑选已接入服务的模型，不支持在此页面新增或删除模型。
 */
@HiltViewModel
class DefaultModelPickerViewModel @Inject constructor(
    observeSettings: ObserveDefaultModelSettingsUseCase,
    private val updateSettings: UpdateDefaultModelSettingsUseCase,
    private val runWhenAgentIdle: RunWhenAgentIdleUseCase,
    private val voiceCapabilities: VoiceCapabilityResolver,
) : ViewModel() {
    private val role = MutableStateFlow(DefaultModelRole.Assistant)
    private val mutableNotice = MutableStateFlow<DefaultModelSettingsNotice?>(null)

    private val settingsSnapshot = observeSettings().stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = DefaultModelSettings(
            instances = emptyList(),
            assistantSelection = null,
            fastSelection = null,
            speechSelection = null,
            ttsSelection = null,
            ttsVoiceId = "",
        ),
    )

    /** 绑定当前路由对应的默认模型用途。 */
    fun bind(targetRole: DefaultModelRole) {
        if (role.value != targetRole) {
            role.value = targetRole
        }
    }

    val uiState: StateFlow<DefaultModelPickerUiState> = combine(
        role,
        settingsSnapshot,
        runWhenAgentIdle.state,
        mutableNotice,
    ) { currentRole, settings, runtimeState, notice ->
        buildUiState(
            role = currentRole,
            settings = settings,
            isMutationBlocked = runtimeState.isBusy,
            notice = notice,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DefaultModelPickerUiState(),
    )

    fun onAction(action: DefaultModelPickerAction) {
        when (action) {
            is DefaultModelPickerAction.SelectModel -> {
                val currentRole = role.value
                mutate {
                    when (currentRole) {
                        DefaultModelRole.Assistant -> updateSettings.assistant(action.selection)
                        DefaultModelRole.Fast -> updateSettings.fast(action.selection)
                        DefaultModelRole.SpeechRecognition -> updateSettings.speech(action.selection)
                        DefaultModelRole.SpeechSynthesis -> updateSettings.tts(action.selection)
                    }
                }
            }
            DefaultModelPickerAction.ConsumeNotice -> mutableNotice.value = null
        }
    }

    private fun mutate(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                when (runWhenAgentIdle { block() }) {
                    is AgentMutationResult.Applied -> Unit
                    AgentMutationResult.BlockedByActiveAgent -> mutableNotice.value =
                        DefaultModelSettingsNotice.ShowToast(R.string.modelsettings_agent_mutation_blocked)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableNotice.value = DefaultModelSettingsNotice.ShowToast(R.string.modelsettings_write_failed)
            }
        }
    }

    private fun buildUiState(
        role: DefaultModelRole,
        settings: DefaultModelSettings,
        isMutationBlocked: Boolean,
        notice: DefaultModelSettingsNotice?,
    ): DefaultModelPickerUiState {
        val configuredInstances = settings.instances.filter { it.isEnabled }
        val rows = when (role) {
            DefaultModelRole.Assistant,
            DefaultModelRole.Fast -> configuredInstances.rows(
                predicate = { ModelCapability.LLM in it.capabilities },
            )
            DefaultModelRole.SpeechRecognition -> configuredInstances.rows(
                predicate = { it.capabilities.any { capability -> capability.isRecognition } },
                requiredCapability = { it.recognitionCapability },
            ).sortedBy { it.capability?.ordinal ?: 0 }
            DefaultModelRole.SpeechSynthesis -> configuredInstances.rows(
                predicate = { ModelCapability.TTS in it.capabilities },
                requiredCapability = { ModelCapability.TTS },
            ).filter { settings.instances.resolveConnection(it.selection()) != null }
                .sortedBy { it.capability?.ordinal ?: 0 }
        }
        val selection: ModelSelection? = when (role) {
            DefaultModelRole.Assistant -> settings.assistantSelection
            DefaultModelRole.Fast -> settings.fastSelection
            DefaultModelRole.SpeechRecognition -> settings.speechSelection
            DefaultModelRole.SpeechSynthesis -> settings.ttsSelection.takeIf {
                settings.instances.resolveConnection(it)?.let { conn ->
                    ModelCapability.TTS in conn.model.capabilities &&
                        conn.templateId?.let { tid -> voiceCapabilities.isSupported(tid, ModelCapability.TTS) } == true
                } == true
            }
        }
        return DefaultModelPickerUiState(
            role = role,
            rows = rows,
            currentSelection = selection,
            isMutationBlocked = isMutationBlocked,
            notice = notice,
        )
    }

    private fun List<ModelServiceInstance>.rows(
        predicate: (Model) -> Boolean,
        requiredCapability: (Model) -> ModelCapability? = { null },
    ): List<SelectableModelRow> = flatMap { instance ->
        instance.connections.flatMap { connection ->
            val templateId = instance.templateId
            connection.models.filter(predicate).map { model ->
                val capability = requiredCapability(model)
                SelectableModelRow(
                    instance = instance,
                    connection = connection,
                    model = model,
                    capability = capability,
                    isSupported = capability == null ||
                        (templateId != null && voiceCapabilities.isSupported(templateId, capability)),
                )
            }
        }
    }
}
