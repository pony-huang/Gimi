package github.ponyhuang.gimi.feature.skills

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import github.ponyhuang.gimi.core.common.concurrent.cancellationAwareRunCatching
import github.ponyhuang.gimi.domain.skills.model.SkillImportFailure
import github.ponyhuang.gimi.domain.skills.model.SkillImportSource
import github.ponyhuang.gimi.domain.skills.model.SkillLibraryState
import github.ponyhuang.gimi.domain.skills.usecase.CommitSkillImportUseCase
import github.ponyhuang.gimi.domain.skills.usecase.DiscardSkillImportUseCase
import github.ponyhuang.gimi.domain.skills.usecase.ObserveSkillLibraryUseCase
import github.ponyhuang.gimi.domain.skills.usecase.PrepareSkillImportUseCase
import github.ponyhuang.gimi.domain.skills.usecase.RemoveSkillUseCase
import github.ponyhuang.gimi.domain.skills.usecase.SetSkillEnabledUseCase
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class SkillsSettingsViewModel @Inject constructor(
    observeLibrary: ObserveSkillLibraryUseCase,
    private val prepareImport: PrepareSkillImportUseCase,
    private val commitImport: CommitSkillImportUseCase,
    private val discardImport: DiscardSkillImportUseCase,
    private val removeSkill: RemoveSkillUseCase,
    private val setSkillEnabled: SetSkillEnabledUseCase,
) : ViewModel() {
    private val mutableState = MutableStateFlow(SkillsSettingsUiState())
    val uiState: StateFlow<SkillsSettingsUiState> = observeLibrary()
        .onEach { if (it == SkillLibraryState.Unavailable) clearPendingInteractions() }
        .combine(mutableState) { library, state -> state.copy(library = library) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SkillsSettingsUiState())
    private var nextPickerRequestId = 0
    private var importJob: Job? = null

    fun onAction(action: SkillsSettingsAction) {
        if (!uiState.value.libraryReady && action != SkillsSettingsAction.ConsumeNotice) return
        when (action) {
            SkillsSettingsAction.OpenUrlDialog ->
                mutableState.update { it.copy(isUrlDialogVisible = true) }
            SkillsSettingsAction.DismissUrlDialog ->
                mutableState.update { it.copy(isUrlDialogVisible = false, urlDraft = "") }
            is SkillsSettingsAction.UrlChanged ->
                mutableState.update { it.copy(urlDraft = action.value) }
            SkillsSettingsAction.SubmitUrl -> submitUrl()
            SkillsSettingsAction.RequestLocalArchive -> {
                if (!mutableState.value.isImporting) {
                    mutableState.update {
                        it.copy(filePickerRequestId = ++nextPickerRequestId)
                    }
                }
            }
            is SkillsSettingsAction.LocalArchiveSelected -> {
                if (action.uri.isNotBlank()) prepare(SkillImportSource.LocalDocument(action.uri))
            }
            is SkillsSettingsAction.FilePickerHandled -> mutableState.update {
                if (it.filePickerRequestId == action.requestId) {
                    it.copy(filePickerRequestId = null)
                } else {
                    it
                }
            }
            SkillsSettingsAction.ConfirmReplacement -> confirmReplacement()
            SkillsSettingsAction.CancelReplacement -> cancelReplacement()
            is SkillsSettingsAction.RequestRemove ->
                mutableState.update { it.copy(pendingRemoval = action.skill) }
            is SkillsSettingsAction.ToggleSkill -> toggleSkill(action)
            SkillsSettingsAction.ConfirmRemoval -> confirmRemoval()
            SkillsSettingsAction.CancelRemoval ->
                mutableState.update { it.copy(pendingRemoval = null) }
            SkillsSettingsAction.ConsumeNotice ->
                mutableState.update { it.copy(notice = null) }
        }
    }

    private fun submitUrl() {
        val url = mutableState.value.urlDraft.trim()
        if (url.isEmpty()) {
            mutableState.update {
                it.copy(notice = SkillsNotice.Failed(SkillImportFailure.Reason.InvalidSource))
            }
            return
        }
        mutableState.update { it.copy(isUrlDialogVisible = false, urlDraft = "") }
        prepare(SkillImportSource.Url(url))
    }

    private fun prepare(source: SkillImportSource) {
        if (mutableState.value.isImporting) return
        mutableState.update { it.copy(isImporting = true, notice = null) }
        importJob = viewModelScope.launch {
            cancellationAwareRunCatching { prepareImport(source) }
                .onSuccess { prepared ->
                    if (prepared.replacesExisting) {
                        mutableState.update {
                            it.copy(
                                isImporting = false,
                                pendingReplacement = prepared,
                            )
                        }
                    } else {
                        install(prepared.id, prepared.name, allowReplace = false)
                    }
                }
                .onFailure(::publishFailure)
        }
    }

    private suspend fun install(preparedId: String, name: String, allowReplace: Boolean) {
        cancellationAwareRunCatching { commitImport(preparedId, allowReplace) }
            .onSuccess {
                mutableState.update {
                    it.copy(
                        isImporting = false,
                        pendingReplacement = null,
                        notice = SkillsNotice.Installed(name),
                    )
                }
            }
            .onFailure { error ->
                cancellationAwareRunCatching { discardImport(preparedId) }
                publishFailure(error)
            }
    }

    private suspend fun clearPendingInteractions() {
        val pending = mutableState.value.pendingReplacement
        importJob?.cancel()
        importJob = null
        mutableState.update {
            it.copy(
                isImporting = false,
                isUrlDialogVisible = false,
                urlDraft = "",
                filePickerRequestId = null,
                pendingReplacement = null,
                pendingRemoval = null,
            )
        }
        pending?.let { cancellationAwareRunCatching { discardImport(it.id) }.onFailure(::publishFailure) }
    }

    private fun confirmReplacement() {
        val pending = mutableState.value.pendingReplacement ?: return
        mutableState.update { it.copy(isImporting = true) }
        importJob = viewModelScope.launch {
            install(pending.id, pending.name, allowReplace = true)
        }
    }

    private fun cancelReplacement() {
        val pending = mutableState.value.pendingReplacement ?: return
        mutableState.update { it.copy(pendingReplacement = null) }
        viewModelScope.launch {
            cancellationAwareRunCatching { discardImport(pending.id) }
                .onFailure(::publishFailure)
        }
    }

    private fun toggleSkill(action: SkillsSettingsAction.ToggleSkill) {
        viewModelScope.launch {
            // 列表状态由仓储流驱动，开关先保持原值，持久化成功后随流刷新。
            cancellationAwareRunCatching {
                setSkillEnabled(action.skill.name, action.enabled)
            }.onFailure(::publishFailure)
        }
    }

    private fun confirmRemoval() {
        val pending = mutableState.value.pendingRemoval ?: return
        mutableState.update { it.copy(pendingRemoval = null) }
        viewModelScope.launch {
            cancellationAwareRunCatching { removeSkill(pending.name) }
                .onSuccess {
                    mutableState.update {
                        it.copy(notice = SkillsNotice.Removed(pending.name))
                    }
                }
                .onFailure(::publishFailure)
        }
    }

    private fun publishFailure(error: Throwable) {
        val reason = (error as? SkillImportFailure)?.reason
            ?: SkillImportFailure.Reason.StorageFailure
        mutableState.update {
            it.copy(
                isImporting = false,
                pendingReplacement = null,
                notice = SkillsNotice.Failed(reason),
            )
        }
    }
}
