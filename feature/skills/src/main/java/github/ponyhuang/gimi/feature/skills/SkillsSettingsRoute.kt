package github.ponyhuang.gimi.feature.skills

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import github.ponyhuang.gimi.domain.skills.model.SkillImportFailure
import github.ponyhuang.gimi.feature.skills.R
import github.ponyhuang.gimi.ui.preference.PreferenceScaffold
import github.ponyhuang.gimi.ui.preference.PreferenceStyle

@Composable
fun SkillsSettingsRoute(
    onBack: () -> Unit,
    onOpenLocalEnvironment: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SkillsSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val archivePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let {
            viewModel.onAction(SkillsSettingsAction.LocalArchiveSelected(it.toString()))
        }
    }

    LaunchedEffect(state.filePickerRequestId) {
        val requestId = state.filePickerRequestId ?: return@LaunchedEffect
        viewModel.onAction(SkillsSettingsAction.FilePickerHandled(requestId))
        archivePicker.launch(arrayOf("application/zip", "application/octet-stream"))
    }

    val noticeMessage = state.notice?.let { notice ->
        when (notice) {
            is SkillsNotice.Installed ->
                stringResource(R.string.skills_notice_installed, notice.name)
            is SkillsNotice.Removed ->
                stringResource(R.string.skills_notice_removed, notice.name)
            is SkillsNotice.Failed -> stringResource(notice.reason.messageResource())
        }
    }
    LaunchedEffect(state.notice, noticeMessage) {
        val message = noticeMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.onAction(SkillsSettingsAction.ConsumeNotice)
    }

    // 对齐 MCP 列表页：标题栏"+"号收安装入口；两种来源用弹出菜单承载，不新增选择页。
    var installMenuExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(state.libraryReady) { if (!state.libraryReady) installMenuExpanded = false }
    PreferenceScaffold(
        style = PreferenceStyle.Compact,
        title = stringResource(R.string.skills_screen_title),
        onBack = onBack,
        actions = {
            Box {
                IconButton(enabled = state.libraryReady, onClick = { installMenuExpanded = true }) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = stringResource(R.string.skills_add),
                    )
                }
                DropdownMenu(
                    expanded = state.libraryReady && installMenuExpanded,
                    onDismissRequest = { installMenuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.skills_import_url)) },
                        onClick = {
                            installMenuExpanded = false
                            viewModel.onAction(SkillsSettingsAction.OpenUrlDialog)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.skills_import_local)) },
                        onClick = {
                            installMenuExpanded = false
                            viewModel.onAction(SkillsSettingsAction.RequestLocalArchive)
                        },
                    )
                }
            }
        },
    ) { scaffoldModifier ->
        Box(modifier = scaffoldModifier.fillMaxSize()) {
            SkillsSettingsScreen(
                state = state,
                onAction = viewModel::onAction,
                onOpenLocalEnvironment = onOpenLocalEnvironment,
                modifier = Modifier.fillMaxSize(),
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

private fun SkillImportFailure.Reason.messageResource(): Int = when (this) {
    SkillImportFailure.Reason.InvalidSource,
    SkillImportFailure.Reason.InvalidSkillName,
    SkillImportFailure.Reason.PreparedImportNotFound,
    SkillImportFailure.Reason.ReplacementNotAllowed,
    -> R.string.skills_error_invalid_source
    SkillImportFailure.Reason.DownloadFailed -> R.string.skills_error_download
    SkillImportFailure.Reason.ArchiveTooLarge -> R.string.skills_error_too_large
    SkillImportFailure.Reason.TooManyEntries -> R.string.skills_error_too_many_entries
    SkillImportFailure.Reason.InvalidStructure -> R.string.skills_error_invalid_structure
    SkillImportFailure.Reason.UnsafeArchive -> R.string.skills_error_unsafe_archive
    SkillImportFailure.Reason.InvalidManifest -> R.string.skills_error_invalid_manifest
    SkillImportFailure.Reason.StorageFailure -> R.string.skills_error_storage
    SkillImportFailure.Reason.EnvironmentUnavailable -> R.string.skills_environment_required
}
