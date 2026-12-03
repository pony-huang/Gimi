package github.ponyhuang.gimi.feature.modelsettings.defaults

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import github.ponyhuang.gimi.core.designsystem.R as DesignR
import github.ponyhuang.gimi.domain.voice.model.CustomVoice
import github.ponyhuang.gimi.domain.voice.model.CustomVoiceScope
import github.ponyhuang.gimi.domain.voice.model.TtsVoice
import github.ponyhuang.gimi.domain.voice.model.VoiceCategory
import github.ponyhuang.gimi.feature.modelsettings.R
import github.ponyhuang.gimi.ui.components.GimiSearchField
import github.ponyhuang.gimi.ui.components.voiceCategoryLabel
import github.ponyhuang.gimi.ui.components.voiceSearchText
import github.ponyhuang.gimi.ui.components.voiceTraitSubtitle
import github.ponyhuang.gimi.ui.preference.PreferenceBanner
import github.ponyhuang.gimi.ui.preference.PreferenceGroupCard
import github.ponyhuang.gimi.ui.preference.PreferenceListItem
import github.ponyhuang.gimi.ui.preference.PreferencePageContainer
import github.ponyhuang.gimi.ui.preference.PreferenceSectionNote
import github.ponyhuang.gimi.ui.preference.PreferenceSectionTitle
import github.ponyhuang.gimi.ui.preference.PreferenceStyle
import github.ponyhuang.gimi.ui.preference.PreferenceTextField
import github.ponyhuang.gimi.ui.preference.preferenceGroupCardColor
import github.ponyhuang.gimi.ui.settings.llmmodel.LLMModelServiceIcon
import github.ponyhuang.gimi.ui.theme.GimiTheme

/**
 * 默认模型设置中的音色管理与选择全屏子页面。
 *
 * 支持实时搜索内置与自定义音色、通过顶栏弹窗新增与当前「厂商 + 具体模型」绑定的自定义音色，
 * 以及仅对自定义音色开放行级删除。
 */
@Composable
fun DefaultVoicePickerScreen(
    state: DefaultVoicePickerUiState,
    onAction: (DefaultVoicePickerAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable(state.target, state.scope?.vendor, state.scope?.modelId) {
        mutableStateOf("")
    }
    val normalizedQuery = query.trim()

    val filteredCustom = remember(state.customVoices, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            state.customVoices
        } else {
            state.customVoices.filter { voice ->
                voice.voiceId.contains(normalizedQuery, ignoreCase = true) ||
                    voice.displayName.contains(normalizedQuery, ignoreCase = true)
            }
        }
    }
    val filteredBuiltIn = remember(state.builtInVoices, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            state.builtInVoices
        } else {
            state.builtInVoices.filter { voice ->
                voice.voiceSearchText().contains(normalizedQuery, ignoreCase = true)
            }
        }
    }

    val systemDefaultTitle = stringResource(R.string.modelsettings_voice_picker_system_default)
    val systemDefaultSubtitle = if (state.defaultVoiceName.isNotBlank()) {
        stringResource(R.string.modelsettings_voice_picker_system_default_named_subtitle, state.defaultVoiceName)
    } else {
        stringResource(R.string.modelsettings_voice_picker_system_default_subtitle)
    }
    val showSystemDefault = state.showSystemDefaultOption && (
        normalizedQuery.isEmpty() ||
            systemDefaultTitle.contains(normalizedQuery, ignoreCase = true) ||
            systemDefaultSubtitle.contains(normalizedQuery, ignoreCase = true)
        )

    PreferencePageContainer(modifier = modifier, style = PreferenceStyle.Compact) {
        if (state.scope == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.modelsettings_voice_picker_unconfigured),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            if (state.boundModelLabel.isNotBlank()) {
                PreferenceSectionNote(
                    text = stringResource(R.string.modelsettings_voice_picker_bound_model, state.boundModelLabel),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                GimiSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(DesignR.string.voice_picker_search),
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

                if (showSystemDefault) {
                    item(key = "section/system-default") {
                        PreferenceGroupCard(modifier = Modifier.padding(top = 4.dp)) {
                            PreferenceListItem(
                                title = systemDefaultTitle,
                                subtitle = systemDefaultSubtitle,
                                rowEnabled = !state.isMutationBlocked,
                                onClick = { onAction(DefaultVoicePickerAction.SelectSystemDefault) },
                                leadingIcon = { iconModifier ->
                                    VoiceVendorLeadingIcon(
                                        serviceId = state.serviceTemplateId,
                                        modifier = iconModifier,
                                    )
                                },
                                trailingContent = {
                                    VoiceSelectionRadio(selected = state.isSystemDefaultSelected)
                                },
                            )
                        }
                    }
                }

                if (filteredCustom.isNotEmpty()) {
                    item(key = "header/custom") {
                        PreferenceSectionTitle(stringResource(DesignR.string.voice_picker_custom_group))
                    }
                    itemsIndexed(
                        items = filteredCustom,
                        key = { _, custom -> "custom/${custom.uid}" },
                    ) { index, custom ->
                        val isFirst = index == 0
                        val isLast = index == filteredCustom.lastIndex
                        CustomVoiceRow(
                            voice = custom,
                            serviceTemplateId = state.serviceTemplateId,
                            selected = !state.isSystemDefaultSelected && state.selectedVoiceId == custom.voiceId,
                            enabled = !state.isMutationBlocked,
                            showDivider = !isLast,
                            onSelect = { onAction(DefaultVoicePickerAction.SelectVoice(custom.voiceId)) },
                            onDelete = { onAction(DefaultVoicePickerAction.RequestDelete(custom.uid)) },
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .clip(lazyVoiceCardShape(isFirst = isFirst, isLast = isLast))
                                .background(preferenceGroupCardColor()),
                        )
                    }
                }

                if (state.isLoading && state.builtInVoices.isEmpty()) {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (filteredBuiltIn.isNotEmpty()) {
                    val categories = VoiceCategory.entries.filter { it != VoiceCategory.Custom }
                    categories.forEach { category ->
                        val voices = filteredBuiltIn.filter { it.category == category }
                        if (voices.isEmpty()) return@forEach
                        item(key = "header/${category.name}") {
                            val label = voiceCategoryLabel(category)
                                ?: stringResource(R.string.modelsettings_voice_picker_builtin_section)
                            PreferenceSectionTitle(label)
                        }
                        itemsIndexed(
                            items = voices,
                            key = { index, voice -> "builtin/${category.name}/$index/${voice.id}" },
                        ) { index, voice ->
                            val isFirst = index == 0
                            val isLast = index == voices.lastIndex
                            BuiltInVoiceRow(
                                voice = voice,
                                serviceTemplateId = state.serviceTemplateId,
                                selected = !state.isSystemDefaultSelected && state.selectedVoiceId == voice.id,
                                enabled = !state.isMutationBlocked,
                                showDivider = !isLast,
                                onSelect = { onAction(DefaultVoicePickerAction.SelectVoice(voice.id)) },
                                modifier = Modifier
                                    .padding(horizontal = 16.dp)
                                    .clip(lazyVoiceCardShape(isFirst = isFirst, isLast = isLast))
                                    .background(preferenceGroupCardColor()),
                            )
                        }
                    }
                } else if (!showSystemDefault && filteredCustom.isEmpty()) {
                    item(key = "empty") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(top = 64.dp),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            Text(
                                text = stringResource(
                                    if (normalizedQuery.isNotEmpty()) {
                                        DesignR.string.voice_picker_no_match
                                    } else {
                                        DesignR.string.voice_picker_no_voices
                                    },
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.isAddDialogOpen) {
        AddCustomVoiceDialog(
            onConfirm = { voiceId, displayName ->
                onAction(DefaultVoicePickerAction.ConfirmAdd(voiceId, displayName))
            },
            onDismiss = { onAction(DefaultVoicePickerAction.DismissAddDialog) },
        )
    }

    state.confirmDelete?.let { deleting ->
        val isActive = !state.isSystemDefaultSelected && state.selectedVoiceId == deleting.voiceId
        DeleteCustomVoiceDialog(
            voiceName = deleting.effectiveName,
            isActive = isActive,
            onConfirm = { onAction(DefaultVoicePickerAction.ConfirmDelete) },
            onDismiss = { onAction(DefaultVoicePickerAction.DismissDelete) },
        )
    }
}

@Composable
private fun CustomVoiceRow(
    voice: CustomVoice,
    serviceTemplateId: String,
    selected: Boolean,
    enabled: Boolean,
    showDivider: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PreferenceListItem(
        title = voice.effectiveName,
        subtitle = voice.voiceId.takeIf { voice.displayName.isNotBlank() && voice.displayName != voice.voiceId },
        modifier = modifier,
        rowEnabled = enabled,
        showDivider = showDivider,
        onClick = onSelect,
        leadingIcon = { iconModifier ->
            VoiceVendorLeadingIcon(serviceId = serviceTemplateId, modifier = iconModifier)
        },
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.modelsettings_voice_picker_custom_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .background(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
                IconButton(
                    onClick = onDelete,
                    enabled = enabled,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.modelsettings_voice_picker_delete_action),
                        tint = if (enabled) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.38f)
                        },
                    )
                }
                VoiceSelectionRadio(selected = selected)
            }
        },
    )
}

@Composable
private fun BuiltInVoiceRow(
    voice: TtsVoice,
    serviceTemplateId: String,
    selected: Boolean,
    enabled: Boolean,
    showDivider: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val traitSubtitle = voice.voiceTraitSubtitle()
    val subtitle = listOfNotNull(
        voice.localName?.takeIf { it.isNotBlank() },
        traitSubtitle.takeIf { it.isNotBlank() },
        voice.id.takeIf { it != voice.name },
    ).joinToString(" · ")
    PreferenceListItem(
        title = voice.name,
        subtitle = subtitle.ifBlank { null },
        modifier = modifier,
        rowEnabled = enabled,
        showDivider = showDivider,
        onClick = onSelect,
        leadingIcon = { iconModifier ->
            VoiceVendorLeadingIcon(serviceId = serviceTemplateId, modifier = iconModifier)
        },
        trailingContent = {
            VoiceSelectionRadio(selected = selected)
        },
    )
}

private fun lazyVoiceCardShape(isFirst: Boolean, isLast: Boolean): RoundedCornerShape = RoundedCornerShape(
    topStart = if (isFirst) 16.dp else 0.dp,
    topEnd = if (isFirst) 16.dp else 0.dp,
    bottomStart = if (isLast) 16.dp else 0.dp,
    bottomEnd = if (isLast) 16.dp else 0.dp,
)

@Composable
private fun VoiceVendorLeadingIcon(
    serviceId: String,
    modifier: Modifier = Modifier,
) {
    LLMModelServiceIcon(
        serviceId = serviceId,
        modifier = modifier,
        contentPadding = 2.dp,
    )
}

/** 单选圆钮本身不拦截点击，统一由整行承载点击涟漪；固定 40dp 槽位对齐所有行。 */
@Composable
private fun VoiceSelectionRadio(selected: Boolean) {
    Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        RadioButton(selected = selected, onClick = null)
    }
}

@Composable
private fun AddCustomVoiceDialog(
    onConfirm: (voiceId: String, displayName: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var voiceId by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.modelsettings_voice_picker_add_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PreferenceTextField(
                    value = voiceId,
                    onValueChange = { voiceId = it },
                    label = { Text(stringResource(R.string.modelsettings_voice_picker_voice_id_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                PreferenceTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text(stringResource(R.string.modelsettings_voice_picker_display_name_label)) },
                    supportingText = { Text(stringResource(R.string.modelsettings_voice_picker_display_name_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = voiceId.isNotBlank(),
                onClick = { onConfirm(voiceId, displayName) },
            ) {
                Text(stringResource(R.string.modelsettings_voice_picker_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(DesignR.string.picker_cancel))
            }
        },
    )
}

@Composable
private fun DeleteCustomVoiceDialog(
    voiceName: String,
    isActive: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.modelsettings_voice_picker_delete_title)) },
        text = {
            Text(
                text = stringResource(
                    if (isActive) {
                        R.string.modelsettings_voice_picker_delete_active_message
                    } else {
                        R.string.modelsettings_voice_picker_delete_message
                    },
                    voiceName,
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.modelsettings_voice_picker_delete_confirm),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(DesignR.string.picker_cancel))
            }
        },
    )
}

// ── 预览 ────────────────────────────────────────────────────

private fun previewVoicePickerState(): DefaultVoicePickerUiState {
    val scope = CustomVoiceScope("openai", "gpt-4o-mini-tts")
    return DefaultVoicePickerUiState(
        target = DefaultVoiceTarget.Tts,
        scope = scope,
        serviceTemplateId = "openai",
        boundModelLabel = "OpenAI · gpt-4o-mini-tts",
        selectedVoiceId = "cosyvoice-v2-clone-01",
        defaultVoiceId = "alloy",
        defaultVoiceName = "Alloy",
        showSystemDefaultOption = true,
        customVoices = listOf(
            CustomVoice("u1", scope, "cosyvoice-v2-clone-01", "我的克隆音色"),
            CustomVoice("u2", scope, "raw-voice-id-02", ""),
        ),
        builtInVoices = listOf(
            TtsVoice("alloy", "Alloy", "英文", "女", "自然 · 通用", VoiceCategory.Flagship),
            TtsVoice("echo", "Echo", "英文", "男", "沉稳 · 对话", VoiceCategory.Flagship),
        ),
    )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 760)
@Preview(name = "Dark", showBackground = true, widthDp = 390, heightDp = 760, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun DefaultVoicePickerScreenPreview() {
    GimiTheme {
        DefaultVoicePickerScreen(
            state = previewVoicePickerState(),
            onAction = {},
        )
    }
}

@Preview(name = "Add Dialog", showBackground = true, widthDp = 390, heightDp = 760)
@Composable
private fun DefaultVoicePickerAddDialogPreview() {
    GimiTheme {
        DefaultVoicePickerScreen(
            state = previewVoicePickerState().copy(isAddDialogOpen = true),
            onAction = {},
        )
    }
}

@Preview(name = "Delete Active Dialog", showBackground = true, widthDp = 390, heightDp = 760)
@Composable
private fun DefaultVoicePickerDeleteDialogPreview() {
    val base = previewVoicePickerState()
    GimiTheme {
        DefaultVoicePickerScreen(
            state = base.copy(confirmDelete = base.customVoices.first()),
            onAction = {},
        )
    }
}
