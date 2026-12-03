package github.ponyhuang.gimi.feature.modelsettings.defaults

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import github.ponyhuang.gimi.domain.conversation.runtime.AgentMutationResult
import github.ponyhuang.gimi.domain.conversation.runtime.isBusy
import github.ponyhuang.gimi.domain.conversation.usecase.RunWhenAgentIdleUseCase
import github.ponyhuang.gimi.domain.modelcatalog.model.DefaultModelSettings
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.resolveConnection
import github.ponyhuang.gimi.domain.modelcatalog.usecase.ObserveDefaultModelSettingsUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.UpdateDefaultModelSettingsUseCase
import github.ponyhuang.gimi.domain.voice.model.CustomVoice
import github.ponyhuang.gimi.domain.voice.model.TtsVoice
import github.ponyhuang.gimi.domain.voice.model.resolveCustomVoiceScope
import github.ponyhuang.gimi.domain.voice.repository.CustomVoiceRepository
import github.ponyhuang.gimi.domain.voice.repository.TtsVoiceRepository
import github.ponyhuang.gimi.domain.voice.repository.VoiceCapabilityResolver
import github.ponyhuang.gimi.domain.voice.repository.VoiceCatalogResolver
import github.ponyhuang.gimi.feature.modelsettings.R
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 默认模型音色管理与选择页 ViewModel：按当前 TTS 或 Realtime 模型加载内置音色，
 * 管理「厂商 + 具体模型」绑定的自定义音色，并在删除生效中的自定义音色时自动回退默认。
 */
@HiltViewModel
class DefaultVoicePickerViewModel @Inject constructor(
    observeSettings: ObserveDefaultModelSettingsUseCase,
    private val updateSettings: UpdateDefaultModelSettingsUseCase,
    private val runWhenAgentIdle: RunWhenAgentIdleUseCase,
    private val ttsVoiceRepository: TtsVoiceRepository,
    private val customVoiceRepository: CustomVoiceRepository,
    private val voiceCapabilities: VoiceCapabilityResolver,
    private val voiceCatalog: VoiceCatalogResolver,
) : ViewModel() {
    private val target = MutableStateFlow(DefaultVoiceTarget.Tts)
    private val ttsVoiceOptions = MutableStateFlow<List<TtsVoice>>(emptyList())
    private val isTtsVoiceLoading = MutableStateFlow(false)
    private val isAddDialogOpen = MutableStateFlow(false)
    private val confirmDelete = MutableStateFlow<CustomVoice?>(null)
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

    init {
        viewModelScope.launch {
            combine(
                target,
                settingsSnapshot.map { settings ->
                    settings.ttsSelection.takeIf { settings.resolveTtsConnection() != null }
                }.distinctUntilChanged(),
            ) { currentTarget, ttsSelection ->
                currentTarget to ttsSelection
            }.collectLatest { (currentTarget, selection) ->
                if (currentTarget != DefaultVoiceTarget.Tts || selection == null) {
                    ttsVoiceOptions.value = emptyList()
                    isTtsVoiceLoading.value = false
                    return@collectLatest
                }
                isTtsVoiceLoading.value = true
                try {
                    ttsVoiceOptions.value = ttsVoiceRepository.getVoices(selection)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    ttsVoiceOptions.value = emptyList()
                } finally {
                    isTtsVoiceLoading.value = false
                }
            }
        }
    }

    /** 绑定当前路由对应的音色目标（TTS 或 Realtime）。 */
    fun bind(voiceTarget: DefaultVoiceTarget) {
        if (target.value != voiceTarget) {
            target.value = voiceTarget
            isAddDialogOpen.value = false
            confirmDelete.value = null
        }
    }

    val uiState: StateFlow<DefaultVoicePickerUiState> = combine(
        combine(target, settingsSnapshot, customVoiceRepository.customVoices) { currentTarget, settings, customs ->
            Triple(currentTarget, settings, customs)
        },
        combine(ttsVoiceOptions, isTtsVoiceLoading) { options, loading -> options to loading },
        runWhenAgentIdle.state,
        combine(isAddDialogOpen, confirmDelete, mutableNotice) { addOpen, deleting, notice ->
            Triple(addOpen, deleting, notice)
        },
    ) { (currentTarget, settings, customs), (loadedTtsVoices, loading), runtimeState, (addOpen, deleting, notice) ->
        buildUiState(
            currentTarget = currentTarget,
            settings = settings,
            allCustomVoices = customs,
            loadedTtsVoices = loadedTtsVoices,
            isTtsLoading = loading,
            isMutationBlocked = runtimeState.isBusy,
            isAddDialogOpen = addOpen,
            confirmDelete = deleting,
            notice = notice,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DefaultVoicePickerUiState(),
    )

    fun onAction(action: DefaultVoicePickerAction) {
        when (action) {
            DefaultVoicePickerAction.OpenAddDialog -> {
                if (currentSnapshot().scope != null) {
                    isAddDialogOpen.value = true
                }
            }
            DefaultVoicePickerAction.DismissAddDialog -> isAddDialogOpen.value = false
            is DefaultVoicePickerAction.ConfirmAdd -> {
                val trimmedId = action.voiceId.trim()
                val trimmedName = action.displayName.trim()
                val scope = currentSnapshot().scope
                if (trimmedId.isEmpty() || scope == null) return
                mutate(onApplied = { isAddDialogOpen.value = false }) {
                    customVoiceRepository.add(scope, trimmedId, trimmedName)
                }
            }
            DefaultVoicePickerAction.SelectSystemDefault -> {
                val snapshot = currentSnapshot()
                mutate {
                    when (snapshot.target) {
                        DefaultVoiceTarget.Tts -> updateSettings.voice(snapshot.defaultVoiceId)
                    }
                }
            }
            is DefaultVoicePickerAction.SelectVoice -> {
                val voiceId = action.voiceId.trim()
                if (voiceId.isEmpty()) return
                val currentTarget = target.value
                mutate {
                    when (currentTarget) {
                        DefaultVoiceTarget.Tts -> updateSettings.voice(voiceId)
                    }
                }
            }
            is DefaultVoicePickerAction.RequestDelete -> {
                confirmDelete.value = currentSnapshot().customVoices.firstOrNull { it.uid == action.uid }
            }
            DefaultVoicePickerAction.DismissDelete -> confirmDelete.value = null
            DefaultVoicePickerAction.ConfirmDelete -> {
                val deleting = confirmDelete.value ?: return
                val snapshot = currentSnapshot()
                mutate(onApplied = { confirmDelete.value = null }) {
                    customVoiceRepository.delete(deleting.uid)
                    // 删除当前正在使用的自定义音色时，自动回退为系统/服务商默认。
                    if (snapshot.selectedVoiceId == deleting.voiceId) {
                        when (snapshot.target) {
                            DefaultVoiceTarget.Tts -> updateSettings.voice(snapshot.defaultVoiceId)
                        }
                    }
                }
            }
            DefaultVoicePickerAction.ConsumeNotice -> mutableNotice.value = null
        }
    }

    /** 不依赖 UI 订阅计算即时状态快照，确保命令式动作始终读取最新模型与列表。 */
    private fun currentSnapshot(): DefaultVoicePickerUiState = buildUiState(
        currentTarget = target.value,
        settings = settingsSnapshot.value,
        allCustomVoices = customVoiceRepository.customVoices.value,
        loadedTtsVoices = ttsVoiceOptions.value,
        isTtsLoading = isTtsVoiceLoading.value,
        isMutationBlocked = runWhenAgentIdle.state.value.isBusy,
        isAddDialogOpen = isAddDialogOpen.value,
        confirmDelete = confirmDelete.value,
        notice = mutableNotice.value,
    )

    private fun mutate(
        onApplied: () -> Unit = {},
        block: suspend () -> Unit,
    ) {
        viewModelScope.launch {
            try {
                when (runWhenAgentIdle { block() }) {
                    is AgentMutationResult.Applied -> onApplied()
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
        currentTarget: DefaultVoiceTarget,
        settings: DefaultModelSettings,
        allCustomVoices: List<CustomVoice>,
        loadedTtsVoices: List<TtsVoice>,
        isTtsLoading: Boolean,
        isMutationBlocked: Boolean,
        isAddDialogOpen: Boolean,
        confirmDelete: CustomVoice?,
        notice: DefaultModelSettingsNotice?,
    ): DefaultVoicePickerUiState = when (currentTarget) {
        DefaultVoiceTarget.Tts -> {
            val connection = settings.resolveTtsConnection()
            val validSelection = settings.ttsSelection.takeIf { connection != null }
            val scope = settings.instances.resolveCustomVoiceScope(validSelection)
            val instanceName = settings.instances.firstOrNull { it.id == validSelection?.instanceId }?.name.orEmpty()
            val modelLabel = connection?.model?.name?.takeIf { it.isNotBlank() } ?: validSelection?.modelId.orEmpty()
            val boundLabel = listOf(instanceName, modelLabel).filter { it.isNotBlank() }.joinToString(" · ")
            val templateId = connection?.templateId
            val builtIn = if (connection == null) {
                emptyList()
            } else {
                loadedTtsVoices.ifEmpty { voiceCatalog.builtInVoices(templateId) }
            }
            val defaultVoice = if (connection == null) {
                null
            } else {
                voiceCatalog.builtInDefaultVoice(templateId, connection.model.id) ?: builtIn.firstOrNull()
            }
            DefaultVoicePickerUiState(
                target = DefaultVoiceTarget.Tts,
                scope = scope,
                serviceTemplateId = templateId.orEmpty(),
                boundModelLabel = boundLabel,
                selectedVoiceId = settings.ttsVoiceId.takeIf { connection != null },
                defaultVoiceId = defaultVoice?.id.orEmpty(),
                defaultVoiceName = defaultVoice?.name.orEmpty(),
                showSystemDefaultOption = connection != null && builtIn.isEmpty(),
                customVoices = if (scope == null) emptyList() else allCustomVoices.filter { it.scope == scope },
                builtInVoices = builtIn,
                isLoading = connection != null && isTtsLoading,
                isAddDialogOpen = isAddDialogOpen,
                confirmDelete = confirmDelete,
                isMutationBlocked = isMutationBlocked,
                notice = notice,
            )
        }
    }

    private fun DefaultModelSettings.resolveTtsConnection() =
        instances.resolveConnection(ttsSelection)?.takeIf { connection ->
            val instanceEnabled = instances.firstOrNull { it.id == ttsSelection?.instanceId }?.isEnabled == true
            instanceEnabled &&
                ModelCapability.TTS in connection.model.capabilities &&
                connection.templateId?.let { voiceCapabilities.isSupported(it, ModelCapability.TTS) } == true
        }
}
