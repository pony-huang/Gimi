package github.ponyhuang.gimi.feature.modelsettings.defaults

import android.annotation.SuppressLint
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import github.ponyhuang.gimi.domain.modelcatalog.model.DefaultModelRole
import github.ponyhuang.gimi.feature.modelsettings.R
import github.ponyhuang.gimi.ui.preference.PreferenceScaffold
import github.ponyhuang.gimi.ui.preference.PreferenceStyle

// effect 携带动态 string res id，无法在组合期用 stringResource 解析，豁免该 lint。
@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun DefaultModelSettingsRoute(
    onBack: () -> Unit,
    /** 进入即打开某用途的选择器；用于通话页「去配置」与用途选择器补配返回。 */
    openRole: DefaultModelRole? = null,
    /** 打开全屏模型选择子页面。 */
    onOpenModelPicker: (DefaultModelRole) -> Unit = {},
    /** 打开全屏音色管理与选择子页面（TTS 或 Realtime）。 */
    onOpenVoicePicker: (DefaultVoiceTarget) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: DefaultModelSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var consumedRole by rememberSaveable { mutableStateOf<DefaultModelRole?>(null) }
    LaunchedEffect(openRole) {
        if (openRole != null && consumedRole != openRole) {
            consumedRole = openRole
            onOpenModelPicker(openRole)
        }
    }

    val noticeMessage = state.notice?.let { notice ->
        when (notice) {
            is DefaultModelSettingsNotice.ShowToast -> stringResource(notice.messageRes)
        }
    }
    LaunchedEffect(state.notice, noticeMessage) {
        val message = noticeMessage ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        viewModel.onAction(DefaultModelSettingsAction.ConsumeNotice)
    }

    PreferenceScaffold(
        style = PreferenceStyle.Compact,
        title = stringResource(R.string.modelsettings_defaults_screen_title),
        onBack = onBack,
        modifier = modifier,
    ) { scaffoldModifier ->
        DefaultModelSettingsScreen(
            state = state,
            onOpenModelPicker = onOpenModelPicker,
            onOpenVoicePicker = onOpenVoicePicker,
            modifier = scaffoldModifier,
        )
    }
}
