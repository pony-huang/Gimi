package github.ponyhuang.gimi.feature.modelsettings.defaults

import android.content.res.Configuration
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import github.ponyhuang.gimi.domain.modelcatalog.model.DefaultModelRole
import github.ponyhuang.gimi.domain.modelcatalog.model.Model
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.feature.modelsettings.R
import github.ponyhuang.gimi.ui.preference.PreferenceBanner
import github.ponyhuang.gimi.ui.preference.PreferenceGroupCard
import github.ponyhuang.gimi.ui.preference.PreferenceListItem
import github.ponyhuang.gimi.ui.preference.PreferencePageContainer
import github.ponyhuang.gimi.ui.preference.PreferenceSectionNote
import github.ponyhuang.gimi.ui.preference.PreferenceSectionTitle
import github.ponyhuang.gimi.ui.preference.PreferenceStyle
import github.ponyhuang.gimi.ui.theme.GimiTheme

@Composable
fun DefaultModelSettingsScreen(
    state: DefaultModelSettingsUiState,
    modifier: Modifier = Modifier,
    /** 导航进入全屏模型选择页。 */
    onOpenModelPicker: (DefaultModelRole) -> Unit = {},
    /** 导航进入全屏音色管理与选择页。 */
    onOpenVoicePicker: (DefaultVoiceTarget) -> Unit = {},
) {
    PreferencePageContainer(modifier = modifier, style = PreferenceStyle.Compact) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            if (state.isMutationBlocked) {
                item { PreferenceBanner(stringResource(R.string.modelsettings_agent_mutation_blocked)) }
            }
            item {
                PreferenceSectionTitle(stringResource(R.string.modelsettings_model_kind_chat))
                PreferenceSectionNote(stringResource(R.string.modelsettings_defaults_section_llm_note))
            }
            item {
                PreferenceGroupCard {
                    DefaultModelOption(
                        icon = Icons.AutoMirrored.Filled.Chat,
                        title = stringResource(R.string.modelsettings_defaults_assistant_title),
                        selection = state.assistantSelection,
                        rows = state.chatModels,
                        showDivider = true,
                        onClick = if (state.isMutationBlocked) null else {
                            { onOpenModelPicker(DefaultModelRole.Assistant) }
                        },
                    )
                    DefaultModelOption(
                        icon = Icons.Default.FlashOn,
                        title = stringResource(R.string.modelsettings_defaults_quick_title),
                        selection = state.fastSelection,
                        rows = state.chatModels,
                        onClick = if (state.isMutationBlocked) null else {
                            { onOpenModelPicker(DefaultModelRole.Fast) }
                        },
                    )
                }
            }
            item {
                PreferenceSectionTitle(stringResource(R.string.modelsettings_model_kind_stt))
                PreferenceSectionNote(stringResource(R.string.modelsettings_defaults_section_stt_note))
            }
            item {
                PreferenceGroupCard {
                    DefaultModelOption(
                        icon = Icons.Default.Mic,
                        title = stringResource(R.string.modelsettings_defaults_stt_title),
                        subtitle = stringResource(R.string.modelsettings_defaults_stt_subtitle),
                        selection = state.speechSelection,
                        rows = state.speechModels,
                        onClick = if (state.isMutationBlocked) null else {
                            { onOpenModelPicker(DefaultModelRole.SpeechRecognition) }
                        },
                    )
                }
            }
            item {
                PreferenceSectionTitle(stringResource(R.string.modelsettings_model_kind_tts))
                PreferenceSectionNote(stringResource(R.string.modelsettings_defaults_section_tts_note))
            }
            item {
                PreferenceGroupCard {
                    DefaultModelOption(
                        icon = Icons.AutoMirrored.Filled.VolumeUp,
                        title = stringResource(R.string.modelsettings_defaults_tts_title),
                        subtitle = stringResource(R.string.modelsettings_defaults_tts_subtitle),
                        selection = state.ttsSelection,
                        rows = state.ttsModels,
                        showDivider = true,
                        onClick = if (state.isMutationBlocked) null else {
                            { onOpenModelPicker(DefaultModelRole.SpeechSynthesis) }
                        },
                    )
                    val voice = state.ttsVoiceOptions.firstOrNull { it.id == state.ttsVoiceId }
                    val enabled = state.ttsModels.any { it.selection() == state.ttsSelection }
                    PreferenceListItem(
                        icon = Icons.Default.GraphicEq,
                        title = stringResource(R.string.modelsettings_defaults_voice_title),
                        subtitle = voice?.name ?: state.ttsVoiceId.ifBlank {
                            if (enabled) stringResource(R.string.modelsettings_voice_picker_system_default) else ""
                        },
                        showDivider = false,
                        onClick = if (enabled && !state.isMutationBlocked) {
                            { onOpenVoicePicker(DefaultVoiceTarget.Tts) }
                        } else {
                            null
                        },
                        iconContainer = Color.Transparent,
                        iconTint = if (enabled) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun DefaultModelOption(
    icon: ImageVector,
    title: String,
    selection: ModelSelection?,
    rows: List<SelectableModelRow>,
    onClick: (() -> Unit)?,
    showDivider: Boolean = false,
    subtitle: String? = null,
) {
    val selected = rows.firstOrNull { it.selection() == selection }
    PreferenceListItem(
        icon = icon,
        title = title,
        subtitle = selected?.let { "${it.model.name} · ${it.instance.name}" } ?: subtitle,
        onClick = onClick,
        showDivider = showDivider,
    )
}

private fun defaultModelSettingsPreviewState(isMutationBlocked: Boolean): DefaultModelSettingsUiState {
    fun previewInstance(
        id: String,
        name: String,
        templateId: String,
        capability: github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability,
        vararg modelIds: String,
    ): github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance {
        val models = modelIds.map { modelId ->
            Model(
                id = modelId,
                name = modelId,
                capabilities = when (capability) {
                    github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability.Realtime ->
                        setOf(ModelCapability.Realtime)
                    else -> setOf(ModelCapability.LLM)
                },
            )
        }
        return github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance(
            id = id,
            name = name,
            templateId = templateId,
            isEnabled = true,
            isOfficialToolsEnabled = true,
            sharedApiKey = "sk-test",
            connections = listOf(
                github.ponyhuang.gimi.domain.modelcatalog.model.ServiceConnection(
                    id = "$id-connection",
                    capability = capability,
                    protocol = github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol.OpenaiChatcompletions,
                    endpoint = "https://api.openai.com/v1",
                    models = models,
                ),
            ),
        )
    }
    val instance = previewInstance(
        "instance-openai", "OpenAI", "openai",
        github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability.Conversation,
        "gpt-4o",
    )
    val row = SelectableModelRow(
        instance = instance,
        connection = instance.connections.first(),
        model = instance.connections.first().models.first(),
    )
    val realtimeInstance = previewInstance(
        "instance-qwen", "Qwen", "qwen",
        github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability.Realtime,
        "qwen-audio-3.1-realtime-plus",
    )
    val realtimeRow = SelectableModelRow(
        instance = realtimeInstance,
        connection = realtimeInstance.connections.first(),
        model = realtimeInstance.connections.first().models.first(),
        capability = ModelCapability.Realtime,
    )
    return DefaultModelSettingsUiState(
        assistantSelection = row.selection(),
        speechSelection = row.selection(),
        ttsSelection = row.selection(),
        ttsVoiceId = "default",
        chatModels = listOf(row),
        speechModels = listOf(row),
        ttsModels = listOf(row),
        isMutationBlocked = isMutationBlocked,
    )
}

@Preview(showBackground = true)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun DefaultModelSettingsScreenPreview() {
    GimiTheme {
        DefaultModelSettingsScreen(
            state = defaultModelSettingsPreviewState(isMutationBlocked = false),
        )
    }
}

@Preview(showBackground = true)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun DefaultModelSettingsScreenBlockedPreview() {
    GimiTheme {
        DefaultModelSettingsScreen(
            state = defaultModelSettingsPreviewState(isMutationBlocked = true),
        )
    }
}
