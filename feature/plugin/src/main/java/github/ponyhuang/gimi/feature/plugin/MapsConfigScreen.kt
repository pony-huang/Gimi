package github.ponyhuang.gimi.feature.plugin

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import github.ponyhuang.gimi.domain.plugin.model.PluginConfigFieldDescriptor
import github.ponyhuang.gimi.domain.plugin.model.PluginMcpTestResult
import github.ponyhuang.gimi.ui.components.GimiSwitch
import github.ponyhuang.gimi.ui.preference.PreferenceBanner
import github.ponyhuang.gimi.ui.preference.PreferenceBannerTone
import github.ponyhuang.gimi.ui.preference.PreferencePageContainer
import github.ponyhuang.gimi.ui.preference.PreferenceSaveBar
import github.ponyhuang.gimi.ui.preference.PreferenceScaffold
import github.ponyhuang.gimi.ui.preference.PreferenceStyle
import github.ponyhuang.gimi.ui.preference.PreferenceTextField
import github.ponyhuang.gimi.ui.preference.preferenceGroupCardColor
import github.ponyhuang.gimi.ui.theme.GimiTheme

internal const val MAPS_PLUGIN_ID = "maps"

/** 地图插件固定配置项的宿主展示资源，对应插件声明的字段和动作 ID。 */
internal enum class MapsProvider(
    val id: String,
    @StringRes val title: Int,
    @StringRes val credentialLabel: Int,
    @DrawableRes val icon: Int,
    val docsUrl: String,
) {
    BAIDU(
        "baidu", R.string.plugin_maps_baidu, R.string.plugin_maps_baidu_credential, R.drawable.ic_maps_baidu,
        "https://lbs.baidu.com/docs/ai?title=mcpserver/quickstart",
    ),
    AMAP(
        "amap", R.string.plugin_maps_amap, R.string.plugin_maps_amap_credential, R.drawable.ic_maps_amap,
        "https://lbs.amap.com/api/mcp-server/gettingstarted",
    ),
    TENCENT(
        "tencent", R.string.plugin_maps_tencent, R.string.plugin_maps_tencent_credential, R.drawable.ic_maps_tencent,
        "https://lbs.qq.com/service/MCPServer/MCPServerGuide/userGuide",
    );

    val credentialKey: String get() = "${id}_key"
    val enabledKey: String get() = "${id}_enabled"
    val testActionId: String get() = "test_$id"
}

@Composable
internal fun MapsConfigScreen(
    state: PluginConfigUiState,
    onAction: (PluginConfigAction) -> Unit,
    onOpenDocs: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fields = state.fields.associateBy(PluginConfigFieldUiState::key)
    val actions = state.actions.associateBy(PluginActionUiState::id)
    PreferenceScaffold(
        style = PreferenceStyle.Compact,
        title = stringResource(R.string.plugin_maps_config_title),
        onBack = onBack,
        bottomBar = {
            if (state.hasFields) {
                PreferenceSaveBar(
                    label = stringResource(R.string.plugin_config_save),
                    onSave = { onAction(PluginConfigAction.Save) },
                    enabled = true,
                )
            }
        },
    ) { contentModifier ->
        PreferencePageContainer(
            modifier = contentModifier.then(modifier),
            style = PreferenceStyle.Compact,
        ) {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        text = stringResource(R.string.plugin_maps_config_intro),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
                if (state.pluginId == MAPS_PLUGIN_ID && !state.hasFields) {
                    item {
                        PreferenceBanner(
                            text = stringResource(R.string.plugin_config_no_fields),
                            tone = PreferenceBannerTone.Info,
                        )
                    }
                }
                items(MapsProvider.entries, key = { it.id }) { provider ->
                    val credential = fields[provider.credentialKey] ?: return@items
                    val toggle = fields[provider.enabledKey] ?: return@items
                    val test = actions[provider.testActionId] ?: return@items
                    MapsProviderCard(
                        provider = provider,
                        credentialValue = credential.value,
                        enabled = toggle.value.toBoolean(),
                        test = test,
                        testEnabled = !state.isAnyActionRunning,
                        onCredentialChange = { onAction(PluginConfigAction.SetValue(credential.key, it)) },
                        onEnabledChange = { onAction(PluginConfigAction.SetValue(toggle.key, it.toString())) },
                        onTest = { onAction(PluginConfigAction.RunAction(test.id)) },
                        onOpenDocs = { onOpenDocs(provider.docsUrl) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapsProviderCard(
    provider: MapsProvider,
    credentialValue: String,
    enabled: Boolean,
    test: PluginActionUiState,
    testEnabled: Boolean,
    onCredentialChange: (String) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onTest: () -> Unit,
    onOpenDocs: () -> Unit,
) {
    val title = stringResource(provider.title)
    val enableDescription = stringResource(R.string.plugin_maps_enable_provider, title)
    val docsDescription = stringResource(R.string.plugin_maps_provider_docs, title)
    val testDescription = stringResource(R.string.plugin_maps_provider_test, title)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = preferenceGroupCardColor(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Image(
                    painter = painterResource(provider.icon),
                    contentDescription = null,
                    modifier = Modifier.size(38.dp).clip(MaterialTheme.shapes.small),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                GimiSwitch(
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                    modifier = Modifier.semantics { contentDescription = enableDescription },
                )
            }
            PreferenceTextField(
                value = credentialValue,
                onValueChange = onCredentialChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(provider.credentialLabel)) },
                placeholder = { Text(stringResource(R.string.plugin_maps_credential_placeholder)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = onOpenDocs,
                    modifier = Modifier.semantics { contentDescription = docsDescription },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                    contentPadding = PaddingValues(start = 0.dp, end = 8.dp),
                ) {
                    Text(stringResource(R.string.plugin_maps_official_docs))
                    Icon(
                        imageVector = Icons.Outlined.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.padding(start = 4.dp).size(14.dp),
                    )
                }
                FilledTonalButton(
                    onClick = onTest,
                    enabled = testEnabled,
                    modifier = Modifier.semantics { contentDescription = testDescription },
                ) {
                    Text(stringResource(
                        if (test.running) R.string.plugin_maps_testing else R.string.plugin_maps_test,
                    ))
                }
            }
            test.mcpResult?.let { MapsConnectionStatus(it) }
        }
    }
}

@Composable
private fun MapsConnectionStatus(result: PluginMcpTestResult) {
    val message = when (result) {
        is PluginMcpTestResult.Connected -> stringResource(R.string.plugin_mcp_test_success, result.toolCount)
        PluginMcpTestResult.MissingCredentials -> stringResource(R.string.plugin_mcp_test_missing_credentials)
        PluginMcpTestResult.Failed -> stringResource(R.string.plugin_mcp_test_failed)
    }
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = if (result is PluginMcpTestResult.Connected) {
            MaterialTheme.colorScheme.tertiary
        } else {
            MaterialTheme.colorScheme.error
        },
        modifier = Modifier.padding(bottom = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Preview(name = "Maps · Default", locale = "zh", showBackground = true, heightDp = 820)
@Composable
private fun MapsDefaultPreview() {
    MapsConfigPreview()
}

@Preview(name = "Maps · Connection result", locale = "zh", uiMode = Configuration.UI_MODE_NIGHT_YES, heightDp = 820)
@Composable
private fun MapsResultPreview() {
    MapsConfigPreview(PluginMcpTestResult.Connected(12))
}

@Composable
private fun MapsConfigPreview(testResult: PluginMcpTestResult? = null) {
    val providers = MapsProvider.entries
    val state = PluginConfigUiState(
        pluginId = MAPS_PLUGIN_ID,
        fields = providers.flatMap { provider ->
            val connected = provider == MapsProvider.AMAP && testResult != null
            listOf(
                PluginConfigFieldUiState(
                    provider.credentialKey, "", PluginConfigFieldDescriptor.Kind.TEXT,
                    value = if (connected) "preview-key" else "",
                ),
                PluginConfigFieldUiState(
                    provider.enabledKey, "", PluginConfigFieldDescriptor.Kind.TOGGLE, value = connected.toString(),
                ),
            )
        },
        actions = providers.map { provider ->
            PluginActionUiState(
                provider.testActionId, "", mcpResult = testResult.takeIf { provider == MapsProvider.AMAP },
            )
        },
    )
    GimiTheme {
        MapsConfigScreen(state, onAction = {}, onOpenDocs = {}, onBack = {})
    }
}
