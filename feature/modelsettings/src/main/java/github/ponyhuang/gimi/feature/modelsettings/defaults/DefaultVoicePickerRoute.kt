package github.ponyhuang.gimi.feature.modelsettings.defaults

import android.annotation.SuppressLint
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import github.ponyhuang.gimi.feature.modelsettings.R
import github.ponyhuang.gimi.ui.preference.PreferenceScaffold
import github.ponyhuang.gimi.ui.preference.PreferenceStyle

// 通知携带动态 string res id，无法在组合期静态展开，与 DefaultModelSettingsRoute 一致豁免。
@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun DefaultVoicePickerRoute(
    target: DefaultVoiceTarget,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DefaultVoicePickerViewModel = hiltViewModel(),
) {
    SideEffect { viewModel.bind(target) }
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
        viewModel.onAction(DefaultVoicePickerAction.ConsumeNotice)
    }

    PreferenceScaffold(
        style = PreferenceStyle.Compact,
        title = stringResource(
            when (target) {
                DefaultVoiceTarget.Tts -> R.string.modelsettings_dialog_pick_voice
            },
        ),
        onBack = onBack,
        actions = {
            IconButton(
                onClick = { viewModel.onAction(DefaultVoicePickerAction.OpenAddDialog) },
                enabled = state.scope != null && !state.isMutationBlocked,
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.modelsettings_voice_picker_add_action),
                )
            }
        },
        modifier = modifier,
    ) { scaffoldModifier ->
        DefaultVoicePickerScreen(
            state = state,
            onAction = viewModel::onAction,
            modifier = scaffoldModifier,
        )
    }
}
