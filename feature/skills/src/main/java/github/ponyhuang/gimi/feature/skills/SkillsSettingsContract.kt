package github.ponyhuang.gimi.feature.skills

import github.ponyhuang.gimi.domain.skills.model.InstalledSkill
import github.ponyhuang.gimi.domain.skills.model.PreparedSkillImport
import github.ponyhuang.gimi.domain.skills.model.SkillImportFailure
import github.ponyhuang.gimi.domain.skills.model.SkillLibraryState

/** 技能设置页的技能库状态、导入交互和一次性提示。 */
data class SkillsSettingsUiState(
    val library: SkillLibraryState = SkillLibraryState.Loading,
    val isImporting: Boolean = false,
    val isUrlDialogVisible: Boolean = false,
    val urlDraft: String = "",
    val filePickerRequestId: Int? = null,
    val pendingReplacement: PreparedSkillImport? = null,
    val pendingRemoval: InstalledSkill? = null,
    val notice: SkillsNotice? = null,
) {
    val skills: List<InstalledSkill> get() = (library as? SkillLibraryState.Available)?.skills.orEmpty()
    val libraryReady: Boolean get() = library is SkillLibraryState.Available
}

sealed interface SkillsNotice {
    data class Installed(val name: String) : SkillsNotice
    data class Removed(val name: String) : SkillsNotice
    data class Failed(val reason: SkillImportFailure.Reason) : SkillsNotice
}

sealed interface SkillsSettingsAction {
    data object OpenUrlDialog : SkillsSettingsAction
    data object DismissUrlDialog : SkillsSettingsAction
    data class UrlChanged(val value: String) : SkillsSettingsAction
    data object SubmitUrl : SkillsSettingsAction
    data object RequestLocalArchive : SkillsSettingsAction
    data class LocalArchiveSelected(val uri: String) : SkillsSettingsAction
    data class FilePickerHandled(val requestId: Int) : SkillsSettingsAction
    data object ConfirmReplacement : SkillsSettingsAction
    data object CancelReplacement : SkillsSettingsAction
    data class RequestRemove(val skill: InstalledSkill) : SkillsSettingsAction
    data class ToggleSkill(val skill: InstalledSkill, val enabled: Boolean) : SkillsSettingsAction
    data object ConfirmRemoval : SkillsSettingsAction
    data object CancelRemoval : SkillsSettingsAction
    data object ConsumeNotice : SkillsSettingsAction
}
