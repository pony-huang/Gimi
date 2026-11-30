package github.ponyhuang.gimi.feature.plugin

import android.content.res.Configuration
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import github.ponyhuang.gimi.domain.plugin.model.PluginConfigFieldDescriptor
import github.ponyhuang.gimi.ui.preference.PreferenceBanner
import github.ponyhuang.gimi.ui.preference.PreferenceBannerTone
import github.ponyhuang.gimi.ui.preference.PreferenceGroupCard
import github.ponyhuang.gimi.ui.preference.PreferencePageContainer
import github.ponyhuang.gimi.ui.preference.PreferenceSaveBar
import github.ponyhuang.gimi.ui.preference.PreferenceScaffold
import github.ponyhuang.gimi.ui.preference.PreferenceStyle
import github.ponyhuang.gimi.ui.preference.PreferenceSwitchRow
import github.ponyhuang.gimi.ui.preference.PreferenceTextField
import github.ponyhuang.gimi.ui.theme.GimiTheme

@Composable
fun PluginConfigRoute(
    pluginId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PluginConfigViewModel = hiltViewModel(),
) {
    LaunchedEffect(pluginId) { viewModel.load(pluginId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    PluginExternalLinkEffect(state.callback) {
        viewModel.onAction(PluginConfigAction.DismissActionCallback)
    }
    val noticeMessage = (state.notice as? PluginConfigNotice.ShowToast)?.let { notice ->
        notice.message ?: notice.messageRes?.let { res ->
            val toolCount = notice.toolCount
            if (toolCount == null) stringResource(res) else stringResource(res, toolCount)
        }
    }
    LaunchedEffect(state.notice, noticeMessage) {
        val message = noticeMessage ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        viewModel.onAction(PluginConfigAction.ConsumeNotice)
    }
    if (pluginId == MAPS_PLUGIN_ID) {
        val uriHandler = LocalUriHandler.current
        val linkError = stringResource(R.string.plugin_maps_open_docs_failed)
        MapsConfigScreen(
            state = state.takeIf { it.pluginId == pluginId } ?: PluginConfigUiState(),
            onAction = viewModel::onAction,
            onOpenDocs = { url ->
                try {
                    uriHandler.openUri(url)
                } catch (_: IllegalArgumentException) {
                    Toast.makeText(context, linkError, Toast.LENGTH_SHORT).show()
                }
            },
            onBack = onBack,
            modifier = modifier,
        )
        return
    }
    PluginOAuthConfigRoute(
        config = state,
        onAction = viewModel::onAction,
        onBack = onBack,
        modifier = modifier,
    )
}

@Composable
fun PluginConfigScreen(
    state: PluginConfigUiState,
    onAction: (PluginConfigAction) -> Unit,
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
    headerContent: @Composable () -> Unit = {},
    showSaveAction: Boolean = true,
) {
    val callback = state.callback
    PreferenceScaffold(
        style = PreferenceStyle.Compact,
        title = stringResource(
            if (callback == null) R.string.plugin_config_title else R.string.plugin_action_callback_title,
        ),
        onBack = if (callback == null) {
            onBack
        } else {
            { onAction(PluginConfigAction.DismissActionCallback) }
        },
        bottomBar = {
            if (callback == null && state.hasFields && showSaveAction) {
                PreferenceSaveBar(
                    label = stringResource(R.string.plugin_config_save),
                    onSave = { onAction(PluginConfigAction.Save) },
                    enabled = true,
                )
            }
        },
    ) { contentModifier ->
        if (callback != null) {
            PluginActionCallbackScreen(
                callback = callback,
                onCallback = { values ->
                    onAction(PluginConfigAction.ReceiveActionCallback(callback.actionId, values))
                },
                modifier = contentModifier,
            )
            return@PreferenceScaffold
        }
        PluginConfigContent(
            state = state,
            onAction = onAction,
            modifier = contentModifier.then(modifier),
            headerContent = headerContent,
        )
    }
}

@Composable
private fun PluginConfigContent(
    state: PluginConfigUiState,
    onAction: (PluginConfigAction) -> Unit,
    modifier: Modifier = Modifier,
    headerContent: @Composable () -> Unit = {},
    showSaveAction: Boolean = true,
) {
    PreferencePageContainer(modifier = modifier, style = PreferenceStyle.Compact) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (!state.hasFields && !state.hasActions) {
                PreferenceBanner(
                    text = stringResource(R.string.plugin_config_no_fields),
                    tone = PreferenceBannerTone.Info,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 12.dp),
            ) {
                item {
                    // 配置字段与动作整组放进一张卡片，行间靠组件自身间距分隔。
                    PreferenceGroupCard {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            headerContent()
                            state.actions.filter { it.id.startsWith(CONFIG_LINK_ACTION_PREFIX) }.forEach { action ->
                                TextButton(
                                    onClick = { onAction(PluginConfigAction.RunAction(action.id)) },
                                    enabled = !state.isAnyActionRunning,
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                ) { Text(action.label) }
                            }
                            state.fields.forEach { field ->
                                when (field.kind) {
                                    PluginConfigFieldDescriptor.Kind.TEXT -> PluginTextField(
                                        field = field,
                                        onValueChange = { onAction(PluginConfigAction.SetValue(field.key, it)) },
                                    )
                                    PluginConfigFieldDescriptor.Kind.TOGGLE -> PluginToggleField(
                                        field = field,
                                        onCheckedChange = { onAction(PluginConfigAction.SetValue(field.key, it.toString())) },
                                    )
                                    PluginConfigFieldDescriptor.Kind.SELECT -> PluginSelectField(
                                        field = field,
                                        onSelect = { onAction(PluginConfigAction.SetValue(field.key, it)) },
                                    )
                                }
                            }
                            state.actions.filterNot { it.id.startsWith(CONFIG_LINK_ACTION_PREFIX) }.forEach { action ->
                                Button(
                                    onClick = { onAction(PluginConfigAction.RunAction(action.id)) },
                                    enabled = !action.running,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        if (action.running) {
                                            stringResource(R.string.plugin_action_running)
                                        } else {
                                            action.label
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

        }
    }
}

@Composable
private fun PluginTextField(
    field: PluginConfigFieldUiState,
    onValueChange: (String) -> Unit,
) {
    PreferenceTextField(
        value = field.value,
        onValueChange = onValueChange,
        label = { Text(field.label) },
        singleLine = true,
        visualTransformation = if (field.secret) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun PluginToggleField(
    field: PluginConfigFieldUiState,
    onCheckedChange: (Boolean) -> Unit,
) {
    PreferenceSwitchRow(
        icon = Icons.Default.Tune,
        title = field.label,
        checked = field.value.toBoolean(),
        onCheckedChange = onCheckedChange,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PluginSelectField(
    field: PluginConfigFieldUiState,
    onSelect: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            text = field.label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 8.dp),
        ) {
            field.options.forEach { option ->
                FilterChip(
                    selected = field.value == option,
                    onClick = { onSelect(option) },
                    label = { Text(option) },
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PluginConfigScreenEmptyPreview() {
    GimiTheme {
        PluginConfigScreen(
            state = PluginConfigUiState(pluginId = "zhihu"),
            onAction = {},
        )
    }
}

@Preview(showBackground = true)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PluginConfigScreenWithFieldsPreview() {
    GimiTheme {
        PluginConfigScreen(
            state = PluginConfigUiState(
                pluginId = "zhihu",
                fields = listOf(
                    PluginConfigFieldUiState(
                        key = "cookie",
                        label = "Cookie",
                        kind = PluginConfigFieldDescriptor.Kind.TEXT,
                        secret = true,
                        value = "z_c4f2",
                    ),
                    PluginConfigFieldUiState(
                        key = "desktop_mode",
                        label = "桌面版模式",
                        kind = PluginConfigFieldDescriptor.Kind.TOGGLE,
                        value = "true",
                    ),
                    PluginConfigFieldUiState(
                        key = "quality",
                        label = "画质",
                        kind = PluginConfigFieldDescriptor.Kind.SELECT,
                        options = listOf("自动", "高清", "标清"),
                        value = "高清",
                    ),
                ),
                actions = listOf(
                    PluginActionUiState(id = "login", label = "授权登录"),
                ),
            ),
            onAction = {},
        )
    }
}

@Preview(name = "网易云登录 · 未登录", showBackground = true)
@Preview(name = "网易云登录 · 未登录深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NeteaseLoginPreview() {
    NeteaseLoginPreviewContent("未登录；点击登录后打开链接，扫码状态将自动更新。")
}

@Preview(name = "网易云登录 · 已授权", showBackground = true)
@Preview(name = "网易云登录 · 已授权深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NeteaseLoginAuthorizedPreview() {
    NeteaseLoginPreviewContent("已登录网易云音乐", authorized = true)
}

@Preview(name = "网易云登录 · 过期", showBackground = true)
@Composable
private fun NeteaseLoginExpiredPreview() {
    NeteaseLoginPreviewContent("登录链接已过期，请重新登录。")
}

@Composable
private fun NeteaseLoginPreviewContent(message: String, authorized: Boolean = false) {
    GimiTheme {
        PluginConfigScreen(
            state = PluginConfigUiState(
                pluginId = "netease",
                fields = listOf(
                    PluginConfigFieldUiState(
                        key = "app_id", label = "App ID",
                        kind = PluginConfigFieldDescriptor.Kind.TEXT,
                    ),
                    PluginConfigFieldUiState(
                        key = "private_key", label = "Private Key",
                        kind = PluginConfigFieldDescriptor.Kind.TEXT, secret = true,
                    ),
                ),
                actions = listOf(
                    PluginActionUiState("link:official", "网易云音乐 CLI 官网 ↗"),
                    PluginActionUiState("oauth_login", if (authorized) "重新登录网易云" else "登录网易云"),
                ),
            ),
            onAction = {},
            showSaveAction = false,
            headerContent = {
                Text(message, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            },
        )
    }
}

@Preview(name = "网易云登录 · 等待确认", showBackground = true)
@Preview(name = "网易云登录 · 等待确认深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NeteaseLoginWaitingPreview() {
    NeteaseLoginPreviewContent("等待网易云客户端确认，登录状态将自动更新。")
}
