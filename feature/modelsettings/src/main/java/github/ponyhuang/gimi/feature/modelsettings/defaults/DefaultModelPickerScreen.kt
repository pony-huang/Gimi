package github.ponyhuang.gimi.feature.modelsettings.defaults

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import github.ponyhuang.gimi.core.designsystem.R as DesignR
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.modelcatalog.model.DefaultModelRole
import github.ponyhuang.gimi.domain.modelcatalog.model.Model
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceConnection
import github.ponyhuang.gimi.feature.modelsettings.R
import github.ponyhuang.gimi.ui.components.GimiSearchField
import github.ponyhuang.gimi.ui.preference.PreferenceBanner
import github.ponyhuang.gimi.ui.preference.PreferenceListItem
import github.ponyhuang.gimi.ui.preference.PreferencePageContainer
import github.ponyhuang.gimi.ui.preference.PreferenceStyle
import github.ponyhuang.gimi.ui.preference.preferenceGroupCardColor
import github.ponyhuang.gimi.ui.settings.llmmodel.LLMModelServiceIcon
import github.ponyhuang.gimi.ui.theme.GimiTheme

/**
 * 默认模型选择全屏子页面：与音色管理页保持一致的列表与搜索样式。
 * 模型选择仅支持检索与切换已配置服务的模型，不提供新增模型入口。
 */
@Composable
fun DefaultModelPickerScreen(
    state: DefaultModelPickerUiState,
    onAction: (DefaultModelPickerAction) -> Unit,
    modifier: Modifier = Modifier,
    onAddService: () -> Unit = {},
) {
    var query by rememberSaveable(state.role) { mutableStateOf("") }
    val normalizedQuery = query.trim()

    val filteredRows = remember(state.rows, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            state.rows
        } else {
            state.rows.filter { row ->
                row.model.name.contains(normalizedQuery, ignoreCase = true) ||
                    row.model.id.contains(normalizedQuery, ignoreCase = true) ||
                    row.instance.name.contains(normalizedQuery, ignoreCase = true)
            }
        }
    }

    val sttLabel = stringResource(R.string.modelsettings_capability_stt)
    val asrLabel = stringResource(R.string.modelsettings_capability_asr)
    val ttsLabel = stringResource(R.string.modelsettings_capability_tts)
    val capabilityLabels = mapOf(
        ModelCapability.STT to sttLabel,
        ModelCapability.ASR to asrLabel,
        ModelCapability.TTS to ttsLabel,
    )
    val unsupportedMessages = mapOf(
        ModelCapability.STT to stringResource(R.string.modelsettings_model_capability_not_supported, sttLabel),
        ModelCapability.ASR to stringResource(R.string.modelsettings_model_capability_not_supported, asrLabel),
        ModelCapability.TTS to stringResource(R.string.modelsettings_model_capability_not_supported, ttsLabel),
    )

    PreferencePageContainer(modifier = modifier, style = PreferenceStyle.Compact) {
        if (state.rows.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.modelsettings_dialog_no_models),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onAddService) {
                        Text(stringResource(R.string.modelsettings_dialog_add_service))
                    }
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                GimiSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.modelsettings_search_model_or_service),
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(DesignR.string.picker_clear_search),
                                )
                            }
                        }
                    } else null,
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
            ) {
                if (state.isMutationBlocked) {
                    item(key = "banner/blocked") {
                        PreferenceBanner(stringResource(R.string.modelsettings_agent_mutation_blocked))
                    }
                }

                if (filteredRows.isEmpty()) {
                    item(key = "empty/search") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(top = 64.dp),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            Text(
                                text = stringResource(DesignR.string.picker_no_search_results),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    itemsIndexed(
                        items = filteredRows,
                        key = { _, row -> "${row.instance.id}/${row.connection.id}/${row.model.id}" },
                    ) { index, row ->
                        val isFirst = index == 0
                        val isLast = index == filteredRows.lastIndex
                        val subtitle = buildList {
                            row.capability?.let { capabilityLabels[it] }?.let { add(it) }
                            add(row.instance.name)
                            if (!row.isSupported) {
                                row.capability?.let { unsupportedMessages[it] }?.let { add(it) }
                            }
                        }.joinToString(" · ")
                        val selection = row.selection()
                        val enabled = row.isSupported && !state.isMutationBlocked
                        PreferenceListItem(
                            title = row.model.name,
                            subtitle = subtitle,
                            rowEnabled = enabled,
                            showDivider = !isLast,
                            onClick = { onAction(DefaultModelPickerAction.SelectModel(selection)) },
                            modifier = Modifier
                                .padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = if (isFirst) 4.dp else 0.dp,
                                )
                                .clip(lazyGroupedCardShape(isFirst = isFirst, isLast = isLast))
                                .background(preferenceGroupCardColor()),
                            leadingIcon = { iconModifier ->
                                LLMModelServiceIcon(
                                    serviceId = row.instance.templateId.orEmpty(),
                                    modifier = iconModifier,
                                    contentPadding = 2.dp,
                                )
                            },
                            trailingContent = {
                                Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                    RadioButton(
                                        selected = selection == state.currentSelection,
                                        onClick = null,
                                        enabled = enabled,
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun lazyGroupedCardShape(isFirst: Boolean, isLast: Boolean): RoundedCornerShape = RoundedCornerShape(
    topStart = if (isFirst) 16.dp else 0.dp,
    topEnd = if (isFirst) 16.dp else 0.dp,
    bottomStart = if (isLast) 16.dp else 0.dp,
    bottomEnd = if (isLast) 16.dp else 0.dp,
)

// ── 预览 ────────────────────────────────────────────────────

private fun previewModelPickerState(): DefaultModelPickerUiState {
    val openai = ModelServiceInstance(
        id = "instance-openai",
        name = "OpenAI",
        templateId = "openai",
        isEnabled = true,
        isOfficialToolsEnabled = true,
        sharedApiKey = "sk-test",
        connections = listOf(
            ServiceConnection(
                id = "conn-chat",
                capability = ServiceCapability.Conversation,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "https://api.openai.com/v1",
                models = listOf(
                    Model("gpt-4o", "GPT-4o"),
                    Model("gpt-4o-mini", "GPT-4o mini"),
                ),
            ),
        ),
    )
    val rows = openai.connections.first().models.map { model ->
        SelectableModelRow(
            instance = openai,
            connection = openai.connections.first(),
            model = model,
        )
    }
    return DefaultModelPickerUiState(
        role = DefaultModelRole.Assistant,
        rows = rows,
        currentSelection = rows.first().selection(),
    )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 760)
@Preview(name = "Dark", showBackground = true, widthDp = 390, heightDp = 760, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun DefaultModelPickerScreenPreview() {
    GimiTheme {
        DefaultModelPickerScreen(
            state = previewModelPickerState(),
            onAction = {},
        )
    }
}
