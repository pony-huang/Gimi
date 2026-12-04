package github.ponyhuang.gimi.ui.components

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import github.ponyhuang.gimi.core.designsystem.R
import github.ponyhuang.gimi.domain.voice.model.CustomVoice
import github.ponyhuang.gimi.domain.voice.model.TtsVoice
import github.ponyhuang.gimi.domain.voice.model.VoiceCategory
import github.ponyhuang.gimi.domain.voice.model.VoiceGender
import github.ponyhuang.gimi.domain.voice.model.traits
import github.ponyhuang.gimi.domain.voice.model.voiceGender
import github.ponyhuang.gimi.ui.preference.PreferenceListItem
import github.ponyhuang.gimi.ui.preference.PreferenceSectionTitle
import github.ponyhuang.gimi.ui.preference.PreferenceTextField
import github.ponyhuang.gimi.ui.preference.preferenceCanvasColor
import github.ponyhuang.gimi.ui.preference.preferenceGroupCardColor
import github.ponyhuang.gimi.ui.settings.llmmodel.LLMModelServiceIcon
import github.ponyhuang.gimi.ui.theme.GimiTheme

/**
 * 音色选择页：抽屉内的纯选择界面，展示当前模型绑定的自定义音色与内置音色。
 *
 * 这是**抽屉内的一页**，不自带 [GimiSheetBase] 外壳：宿主把本页放进同一个抽屉的
 * `AnimatedContent` 里，点返回箭头翻回来源设置页。标题行、搜索胶囊与列表由
 * [GimiSearchableSheetPage] 骨架统一给出——搜索不再常驻，点标题行尾的搜索图标
 * 原位展开成胶囊输入框，抽屉升高、列表收起、结果平铺；抽屉内**不提供新增或删除音色**
 * 入口，自定义音色的增删统一在默认模型设置子页面管理。
 *
 * 列表态按分类分组展示；搜索态平铺展示命中项，不区分分组。
 *
 * 模块归属说明（AGENTS.md 共享豁免，与 `LLMModelServiceIcon` 同类）：
 * 本组件及公开音色展示辅助函数与 `:feature:modelsettings` 的音色管理页共用同一套音色文案与领域类型，
 * 落在 `:core:designsystem` 避免两套实现分叉。
 *
 * @param title 标题行标题（如「播放音色」）。
 * @param currentVoiceId 当前生效的音色 ID；为空表示使用厂商缺省音色。
 * @param options 当前模型可用的音色列表（含按模型绑定的自定义音色与系统音色）。
 * @param isLoading 音色表是否仍在加载；加载中不把空列表当成「没有内置音色」。
 * @param isSearching 是否处于搜索态；由宿主提升持有，宿主的返回键先收搜索。
 * @param onSearchingChange 进入/退出搜索态；退出后本页自动清空搜索词。
 * @param onPick 选中音色；调用后宿主负责翻回上一级页面。
 * @param onBack 收起态返回箭头：回来源设置页。
 * @param onClose 收起态 ✕：关闭整个抽屉。
 * @param initialQuery 搜索框初值；生产调用保持空串，仅供预览构造「搜索中」状态。
 */
@Composable
fun VoicePickerPage(
    title: String,
    currentVoiceId: String,
    options: List<TtsVoice>,
    isLoading: Boolean,
    isSearching: Boolean,
    onSearchingChange: (Boolean) -> Unit,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    initialQuery: String = "",
    serviceTemplateId: String = "",
    customVoices: List<CustomVoice> = emptyList(),
    canManageCustomVoices: Boolean = false,
    onAddCustomVoice: ((voiceId: String, displayName: String) -> Unit)? = null,
    onDeleteCustomVoice: ((uid: String) -> Unit)? = null,
) {
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var isAddDialogOpen by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<CustomVoice?>(null) }
    // 退出搜索时统一清词：无论从胶囊 ✕ 还是宿主返回键退出，下次展开都不残留旧词。
    var wasSearching by remember { mutableStateOf(isSearching) }
    LaunchedEffect(isSearching) {
        if (wasSearching && !isSearching) query = ""
        wasSearching = isSearching
    }

    // 过场中的旧页面还会短暂存在，回调必须指向最新一次组合的宿主状态，不能用快照值。
    val currentOnPick by rememberUpdatedState(onPick)
    val currentOnBack by rememberUpdatedState(onBack)
    // 提交后由宿主翻回来源设置页：抽屉保持打开，选中值随数据流在设置页原地更新。
    val commit: (String) -> Unit = { voiceId ->
        currentOnPick(voiceId)
        currentOnBack()
    }

    GimiSearchableSheetPage(
        title = title,
        isSearching = isSearching,
        query = query,
        onQueryChange = { query = it },
        onOpenSearch = { onSearchingChange(true) },
        onExitSearch = { onSearchingChange(false) },
        onBack = currentOnBack,
        onClose = onClose,
        modifier = modifier,
        listContent = {
            VoiceListPanel(
                currentVoiceId = currentVoiceId,
                options = options,
                isLoading = isLoading,
                onPick = commit,
                serviceTemplateId = serviceTemplateId,
                customVoices = customVoices,
                canAddCustomVoice = canManageCustomVoices && onAddCustomVoice != null,
                onOpenAddDialog = { isAddDialogOpen = true },
                onRequestDelete = if (canManageCustomVoices && onDeleteCustomVoice != null) {
                    { customVoice -> confirmDelete = customVoice }
                } else {
                    null
                },
            )
        },
        searchContent = {
            VoiceSearchPanel(
                currentVoiceId = currentVoiceId,
                options = options,
                isLoading = isLoading,
                query = query,
                onPick = commit,
                serviceTemplateId = serviceTemplateId,
                customVoices = customVoices,
                onRequestDelete = if (canManageCustomVoices && onDeleteCustomVoice != null) {
                    { customVoice -> confirmDelete = customVoice }
                } else {
                    null
                },
            )
        },
    )

    if (isAddDialogOpen && onAddCustomVoice != null) {
        AddCustomVoiceSheetDialog(
            onDismiss = { isAddDialogOpen = false },
            onConfirm = { voiceId, displayName ->
                onAddCustomVoice(voiceId, displayName)
                isAddDialogOpen = false
            },
        )
    }

    confirmDelete?.let { deleting ->
        if (onDeleteCustomVoice != null) {
            DeleteCustomVoiceSheetDialog(
                voice = deleting,
                isActive = deleting.voiceId == currentVoiceId,
                onDismiss = { confirmDelete = null },
                onConfirm = {
                    onDeleteCustomVoice(deleting.uid)
                    confirmDelete = null
                },
            )
        }
    }
}

@Composable
private fun VoiceListPanel(
    currentVoiceId: String,
    options: List<TtsVoice>,
    isLoading: Boolean,
    onPick: (String) -> Unit,
    serviceTemplateId: String = "",
    customVoices: List<CustomVoice> = emptyList(),
    canAddCustomVoice: Boolean = false,
    onOpenAddDialog: () -> Unit = {},
    onRequestDelete: ((CustomVoice) -> Unit)? = null,
) {
    // 列表在抽屉主体内滚动：优先使用抽屉扣掉标题后剩下的高度上限，抽屉外（预览）才回落屏高比例。
    val sheetBodyMax = LocalGimiSheetBodyMaxHeight.current
    val listMaxHeight = if (sheetBodyMax != Dp.Unspecified) {
        sheetBodyMax
    } else {
        (LocalConfiguration.current.screenHeightDp.dp * 0.6f).coerceAtMost(520.dp)
    }

    val hasUnlistedCustomCurrent = currentVoiceId.isNotBlank() && options.none { it.id == currentVoiceId }

    Column(modifier = Modifier.fillMaxWidth()) {
        when {
            isLoading -> Box(
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp.coerceAtMost(listMaxHeight), max = listMaxHeight),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            options.isEmpty() && !hasUnlistedCustomCurrent && !canAddCustomVoice -> PickerEmptyText(
                text = stringResource(R.string.voice_picker_no_voices),
                modifier = Modifier.heightIn(min = 120.dp.coerceAtMost(listMaxHeight), max = listMaxHeight),
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = listMaxHeight),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                if (canAddCustomVoice) {
                    item(key = "add-custom-voice") {
                        PreferenceListItem(
                            title = stringResource(R.string.voice_picker_add_action),
                            subtitle = null,
                            showDivider = false,
                            onClick = onOpenAddDialog,
                            leadingIcon = { iconModifier ->
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = iconModifier,
                                )
                            },
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .clip(lazyVoiceCardShape(isFirst = true, isLast = true))
                                .background(preferenceGroupCardColor()),
                        )
                    }
                }
                if (hasUnlistedCustomCurrent) {
                    item(key = "header/unlisted-custom") {
                        PreferenceSectionTitle(stringResource(R.string.voice_picker_custom_group))
                    }
                    item(key = "unlisted-custom/$currentVoiceId") {
                        PreferenceListItem(
                            title = currentVoiceId,
                            subtitle = stringResource(R.string.voice_picker_custom_subtitle),
                            showDivider = false,
                            onClick = { onPick(currentVoiceId) },
                            leadingIcon = if (serviceTemplateId.isNotBlank()) {
                                { iconModifier -> VoiceVendorLeadingIcon(serviceId = serviceTemplateId, modifier = iconModifier) }
                            } else {
                                null
                            },
                            trailingContent = { VoiceSelectionRadio(selected = true) },
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .clip(lazyVoiceCardShape(isFirst = true, isLast = true))
                                .background(preferenceGroupCardColor()),
                        )
                    }
                }
                VoiceCategory.entries.forEach { category ->
                    if (category == VoiceCategory.Custom && customVoices.isNotEmpty() && onRequestDelete != null) {
                        item(key = "header/${category.name}") {
                            VoiceGroupHeader(category)
                        }
                        itemsIndexed(
                            items = customVoices,
                            key = { _, custom -> "custom/${custom.uid}" },
                        ) { index, custom ->
                            VoicePickerCustomRow(
                                voice = custom,
                                serviceTemplateId = serviceTemplateId,
                                selected = custom.voiceId == currentVoiceId,
                                showDivider = index < customVoices.lastIndex,
                                onSelect = { onPick(custom.voiceId) },
                                onDelete = { onRequestDelete(custom) },
                                modifier = Modifier
                                    .padding(horizontal = 16.dp)
                                    .clip(lazyVoiceCardShape(isFirst = index == 0, isLast = index == customVoices.lastIndex))
                                    .background(preferenceGroupCardColor()),
                            )
                        }
                    } else {
                        val voices = options.filter { it.category == category }
                        if (voices.isEmpty()) return@forEach
                        item(key = "header/${category.name}") {
                            VoiceGroupHeader(category)
                        }
                        // 自定义音色允许重复保存相同 voiceId，带上下标避免 LazyColumn 键冲突。
                        itemsIndexed(
                            items = voices,
                            key = { index, voice -> "${category.name}/$index/${voice.id}" },
                        ) { index, voice ->
                            VoicePickerBuiltInRow(
                                voice = voice,
                                serviceTemplateId = serviceTemplateId,
                                selected = voice.id == currentVoiceId,
                                showDivider = index < voices.lastIndex,
                                onSelect = { onPick(voice.id) },
                                modifier = Modifier
                                    .padding(horizontal = 16.dp)
                                    .clip(lazyVoiceCardShape(isFirst = index == 0, isLast = index == voices.lastIndex))
                                    .background(preferenceGroupCardColor()),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceSearchPanel(
    currentVoiceId: String,
    options: List<TtsVoice>,
    isLoading: Boolean,
    query: String,
    onPick: (String) -> Unit,
    serviceTemplateId: String = "",
    customVoices: List<CustomVoice> = emptyList(),
    onRequestDelete: ((CustomVoice) -> Unit)? = null,
) {
    val normalizedQuery = query.trim()
    val visible = options.filter { voice ->
        voice.voiceSearchText().contains(normalizedQuery, ignoreCase = true)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            isLoading -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            // 搜索态的空 query 是「还没输入」的引导态，与无命中区分开。
            normalizedQuery.isEmpty() -> PickerEmptyText(
                text = stringResource(R.string.voice_picker_search_hint),
                modifier = Modifier.fillMaxSize(),
            )

            visible.isEmpty() -> PickerEmptyText(
                text = stringResource(R.string.voice_picker_no_match),
                modifier = Modifier.fillMaxSize(),
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
            ) {
                // 搜索结果平铺展示：搜索态是独立模式，分组标题只在列表态保留。
                itemsIndexed(
                    items = visible,
                    key = { index, voice -> "search/$index/${voice.id}" },
                ) { index, voice ->
                    val rowModifier = Modifier
                        .padding(horizontal = 16.dp)
                        .clip(lazyVoiceCardShape(isFirst = index == 0, isLast = index == visible.lastIndex))
                        .background(preferenceGroupCardColor())
                    val custom = if (voice.category == VoiceCategory.Custom) {
                        customVoices.firstOrNull { it.voiceId == voice.id }
                    } else {
                        null
                    }
                    if (custom != null && onRequestDelete != null) {
                        VoicePickerCustomRow(
                            voice = custom,
                            serviceTemplateId = serviceTemplateId,
                            selected = custom.voiceId == currentVoiceId,
                            showDivider = index < visible.lastIndex,
                            onSelect = { onPick(custom.voiceId) },
                            onDelete = { onRequestDelete(custom) },
                            modifier = rowModifier,
                        )
                    } else {
                        VoicePickerBuiltInRow(
                            voice = voice,
                            serviceTemplateId = serviceTemplateId,
                            selected = voice.id == currentVoiceId,
                            showDivider = index < visible.lastIndex,
                            onSelect = { onPick(voice.id) },
                            modifier = rowModifier,
                        )
                    }
                }
            }
        }
    }
}

/** 音色列表内置音色行（隐藏音色 ID），供语音抽屉与默认模型设置音色页共用。 */
@Composable
fun VoicePickerBuiltInRow(
    voice: TtsVoice,
    serviceTemplateId: String,
    selected: Boolean,
    showDivider: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val traitSubtitle = voice.voiceTraitSubtitle()
    val subtitle = listOfNotNull(
        voice.localName?.takeIf { it.isNotBlank() },
        traitSubtitle.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    PreferenceListItem(
        title = voice.name,
        subtitle = subtitle.ifBlank { null },
        modifier = modifier,
        rowEnabled = enabled,
        showDivider = showDivider,
        onClick = onSelect,
        leadingIcon = if (serviceTemplateId.isNotBlank()) {
            { iconModifier -> VoiceVendorLeadingIcon(serviceId = serviceTemplateId, modifier = iconModifier) }
        } else {
            null
        },
        trailingContent = {
            VoiceSelectionRadio(selected = selected)
        },
    )
}

/** 音色列表自定义音色行（保留音色 ID 副标题、标签与删除按钮），供语音抽屉与默认模型设置音色页共用。 */
@Composable
fun VoicePickerCustomRow(
    voice: CustomVoice,
    serviceTemplateId: String,
    selected: Boolean,
    showDivider: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val displayName = voice.displayName.ifBlank { voice.voiceId }
    PreferenceListItem(
        title = displayName,
        subtitle = voice.voiceId.takeIf { voice.displayName.isNotBlank() && voice.displayName != voice.voiceId },
        modifier = modifier,
        rowEnabled = enabled,
        showDivider = showDivider,
        onClick = onSelect,
        leadingIcon = if (serviceTemplateId.isNotBlank()) {
            { iconModifier -> VoiceVendorLeadingIcon(serviceId = serviceTemplateId, modifier = iconModifier) }
        } else {
            null
        },
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.voice_picker_custom_badge),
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
                        contentDescription = stringResource(R.string.voice_picker_delete_action),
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

/** 分组列表卡片圆角：首项上圆角、末项下圆角，中间项直角无缝衔接。 */
fun lazyVoiceCardShape(isFirst: Boolean, isLast: Boolean): RoundedCornerShape = RoundedCornerShape(
    topStart = if (isFirst) 16.dp else 0.dp,
    topEnd = if (isFirst) 16.dp else 0.dp,
    bottomStart = if (isLast) 16.dp else 0.dp,
    bottomEnd = if (isLast) 16.dp else 0.dp,
)

/** 音色行左侧服务商图标。 */
@Composable
fun VoiceVendorLeadingIcon(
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
fun VoiceSelectionRadio(selected: Boolean) {
    Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        RadioButton(selected = selected, onClick = null)
    }
}

@Composable
private fun AddCustomVoiceSheetDialog(
    onDismiss: () -> Unit,
    onConfirm: (voiceId: String, displayName: String) -> Unit,
) {
    var voiceId by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    val canSave = voiceId.isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.voice_picker_add_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PreferenceTextField(
                    value = voiceId,
                    onValueChange = { voiceId = it },
                    label = { Text(stringResource(R.string.voice_picker_voice_id_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next,
                    ),
                )
                PreferenceTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text(stringResource(R.string.voice_picker_display_name_label)) },
                    placeholder = { Text(stringResource(R.string.voice_picker_display_name_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Done,
                    ),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(voiceId.trim(), displayName.trim()) },
                enabled = canSave,
            ) {
                Text(stringResource(R.string.voice_picker_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.picker_cancel))
            }
        },
    )
}

@Composable
private fun DeleteCustomVoiceSheetDialog(
    voice: CustomVoice,
    isActive: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val label = voice.displayName.ifBlank { voice.voiceId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.voice_picker_delete_title)) },
        text = {
            Text(
                if (isActive) {
                    stringResource(R.string.voice_picker_delete_active_message, label)
                } else {
                    stringResource(R.string.voice_picker_delete_message, label)
                },
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(R.string.voice_picker_delete_confirm),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.picker_cancel))
            }
        },
    )
}

/** 居中的空态文案；抽屉内不做任何新增出口，无命中只给文字。 */
@Composable
private fun PickerEmptyText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 64.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun VoiceGroupHeader(category: VoiceCategory) {
    val label = voiceCategoryLabel(category) ?: return
    PreferenceSectionTitle(label)
}

/** 音色检索全字段拼接文本，供语音抽屉与设置页音色管理共用。 */
fun TtsVoice.voiceSearchText(): String =
    listOfNotNull(name, id, localName, language, gender, description).joinToString(" ")

/** 音色副标题：保留性别与声线特质（小语种以语种代替），供语音抽屉与设置页音色管理共用。 */
@Composable
fun TtsVoice.voiceTraitSubtitle(): String {
    val traitText = traits.joinToString("、").ifBlank { language.orEmpty() }
    return listOfNotNull(
        voiceGenderLabel(voiceGender).ifBlank { null },
        traitText.ifBlank { null },
    ).joinToString(" · ")
}

/** 音色性别本地化标签。 */
@Composable
fun voiceGenderLabel(gender: VoiceGender): String = when (gender) {
    VoiceGender.Female -> stringResource(R.string.voice_gender_female)
    VoiceGender.Male -> stringResource(R.string.voice_gender_male)
    VoiceGender.Child -> stringResource(R.string.voice_gender_child)
    VoiceGender.Unspecified -> ""
}

/** 音色分类本地化标题；无分类时返回 null。 */
@Composable
fun voiceCategoryLabel(category: VoiceCategory): String? = when (category) {
    VoiceCategory.Custom -> stringResource(R.string.voice_picker_custom_group)
    VoiceCategory.Flagship -> stringResource(R.string.voice_group_flagship)
    VoiceCategory.Multilingual -> stringResource(R.string.voice_group_multilingual)
    VoiceCategory.QualityChinese -> stringResource(R.string.voice_group_quality_chinese)
    VoiceCategory.QualityEnglish -> stringResource(R.string.voice_group_quality_english)
    VoiceCategory.Other -> stringResource(R.string.voice_group_other)
    VoiceCategory.Minority -> stringResource(R.string.voice_group_minority)
    VoiceCategory.Unspecified -> null
}

// ── 预览 ────────────────────────────────────────────────────

private fun voicePickerPreviewVoices(): List<TtsVoice> = listOf(
    TtsVoice("cosyvoice-clone-01", "我的克隆音色", null, null, "cosyvoice-clone-01", VoiceCategory.Custom),
    TtsVoice("longanlingxin_v3.1", "龙安灵心", "中文、英文", "女", "知心温暖 · 社交陪伴", VoiceCategory.Flagship),
    TtsVoice("qingshe_v3.1", "青涩青年音色", "中文（普通话）", "男", "青涩 · 社交陪伴", VoiceCategory.Flagship),
    TtsVoice("jingying_v3.1", "精英青年音色", "中文（普通话）", "男", "沉稳 · 社交陪伴", VoiceCategory.Flagship),
    TtsVoice("xunanchuan_v3.1", "许南川", "中文、英文", "男", "磁性、真诚 · 社交陪伴", VoiceCategory.Flagship),
    TtsVoice("longanhuan_v3.1", "龙安欢", "中文、英文", "女", "开朗、热情 · 社交陪伴", VoiceCategory.Flagship),
    TtsVoice("yuxiaoyun_v3.1", "于小云", "中文（普通话）", "女", "元气、亲切、自然 · 广告营销", VoiceCategory.QualityChinese),
    TtsVoice("qiaoxiaojiao_v3.1", "乔小娇", "中文（普通话）", "女", "俏丽、可爱 · 有声书", VoiceCategory.QualityChinese),
    TtsVoice("Emily_v3.1", "Emily", "英文", "女", "英式女声", VoiceCategory.QualityEnglish),
    TtsVoice("longke_v3.1", "龙可", "中文（普通话）", "儿童", "懵懂 · 童声", VoiceCategory.Other),
    TtsVoice(
        "qwen-audio-3.1-tts-flash-zora_bg",
        "Zora",
        "保加利亚语",
        "男",
        null,
        VoiceCategory.Minority,
        localName = "Зора",
    ),
)

/** 预览按抽屉页面的真实底色渲染，直接展示标题行 + 列表/搜索态，不套模态外壳。 */
@Composable
private fun VoicePickerPagePreviewHost(
    currentVoiceId: String,
    options: List<TtsVoice>,
    isSearching: Boolean = false,
    initialQuery: String = "",
    title: String = "播放音色",
) {
    GimiTheme {
        Surface(color = preferenceCanvasColor()) {
            VoicePickerPage(
                title = title,
                currentVoiceId = currentVoiceId,
                options = options,
                isLoading = false,
                isSearching = isSearching,
                onSearchingChange = {},
                onPick = {},
                onBack = {},
                onClose = {},
                initialQuery = initialQuery,
                serviceTemplateId = "qwen",
            )
        }
    }
}

@Preview(name = "音色选择页 · 浅色", showBackground = true, widthDp = 390, heightDp = 700)
@Preview(
    name = "音色选择页 · 深色",
    showBackground = true,
    widthDp = 390,
    heightDp = 700,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun VoicePickerPagePreview() {
    VoicePickerPagePreviewHost(
        currentVoiceId = "longanlingxin_v3.1",
        options = voicePickerPreviewVoices(),
    )
}

@Preview(name = "音色选择页 · 搜索命中", showBackground = true, widthDp = 390, heightDp = 700)
@Preview(
    name = "音色选择页 · 搜索命中 · 深色",
    showBackground = true,
    widthDp = 390,
    heightDp = 700,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun VoicePickerPageSearchPreview() {
    VoicePickerPagePreviewHost(
        currentVoiceId = "longanlingxin_v3.1",
        options = voicePickerPreviewVoices(),
        isSearching = true,
        initialQuery = "青年",
    )
}

@Preview(name = "音色选择页 · 无内置音色", showBackground = true, widthDp = 390, heightDp = 700)
@Composable
private fun VoicePickerPageEmptyPreview() {
    VoicePickerPagePreviewHost(
        currentVoiceId = "",
        options = emptyList(),
        title = "会话音色",
    )
}
