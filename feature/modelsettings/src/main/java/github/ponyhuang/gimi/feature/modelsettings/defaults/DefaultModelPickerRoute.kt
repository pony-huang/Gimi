package github.ponyhuang.gimi.feature.modelsettings.defaults

import android.annotation.SuppressLint
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import github.ponyhuang.gimi.domain.modelcatalog.model.DefaultModelRole
import github.ponyhuang.gimi.feature.modelsettings.R
import github.ponyhuang.gimi.ui.preference.PreferenceScaffold
import github.ponyhuang.gimi.ui.preference.PreferenceStyle

// 通知携带动态 string res id，无法在组合期静态展开，与 DefaultModelSettingsRoute 一致豁免。
@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun DefaultModelPickerRoute(
    role: DefaultModelRole,
    onBack: () -> Unit,
    onAddService: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: DefaultModelPickerViewModel = hiltViewModel(),
) {
    SideEffect { viewModel.bind(role) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val noticeMessage = state.notice?.let { notice ->
        when (notice) {
            is DefaultModelSettingsNotice.ShowToast -> stringResource(notice.messageRes)
        }
    }
    LaunchedEffect(state.notice, noticeMessage) {
        val message = noticeMessage ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        viewModel.onAction(DefaultModelPickerAction.ConsumeNotice)
    }

    PreferenceScaffold(
        style = PreferenceStyle.Compact,
        title = stringResource(
            when (role) {
                DefaultModelRole.Assistant -> R.string.modelsettings_dialog_pick_assistant
                DefaultModelRole.Fast -> R.string.modelsettings_dialog_pick_quick
                DefaultModelRole.SpeechRecognition -> R.string.modelsettings_dialog_pick_stt
                DefaultModelRole.SpeechSynthesis -> R.string.modelsettings_dialog_pick_tts
            },
        ),
        onBack = onBack,
        modifier = modifier,
    ) { scaffoldModifier ->
        DefaultModelPickerScreen(
            state = state,
            onAction = viewModel::onAction,
            onAddService = onAddService,
            modifier = scaffoldModifier,
        )
    }
}
