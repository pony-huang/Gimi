package github.ponyhuang.gimi.feature.chat

import android.net.Uri
import android.content.Context
import android.content.Intent
import github.ponyhuang.gimi.domain.conversation.model.AttachmentCategory
import github.ponyhuang.gimi.domain.conversation.model.DraftAttachment
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import github.ponyhuang.gimi.feature.chat.R
import github.ponyhuang.gimi.ui.theme.GimiTheme
import kotlinx.coroutines.launch

/**
 * Default implementation of the leading content of the chat composer.
 *
 * Renders the button that opens the system photo picker.
 */
@Composable
internal fun DefaultComposerLeadingContent(params: ComposerLeadingContentParams) {
    val colorScheme = MaterialTheme.colorScheme
    // 会话工具配置未加载完时禁用附件入口，保证弹窗打开即持有可编辑配置。
    val isEnabled = !params.isGenerating && params.configurationReady
    FilledTonalIconButton(
        enabled = isEnabled,
        onClick = params.onAttachmentsClick,
        modifier = Modifier
            .size(36.dp)
            .testTag("chat_composer_add"),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = colorScheme.surfaceContainerHigh,
            contentColor = composerActionIconColor(colorScheme, enabled = true),
            disabledContainerColor = colorScheme.surfaceContainerHigh.copy(alpha = 0.5f),
            disabledContentColor = composerActionIconColor(colorScheme, enabled = false),
        ),
    ) {
        Icon(
            painter = painterResource(R.drawable.stream_ai_compose_ic_add),
            contentDescription = stringResource(R.string.stream_ai_compose_composer_add_attachments_button),
            modifier = Modifier.size(18.dp),
            tint = composerActionIconColor(colorScheme, enabled = isEnabled),
        )
    }
}

/**
 * Default implementation of the input content of the chat composer.
 *
 * Renders the text field together with the speech-to-text and send/stop controls.
 */
@Composable
internal fun DefaultComposerInputContent(
    modifier: Modifier,
    params: ComposerInputContentParams,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val transcribing = params.voiceInputState as? VoiceInputUiState.Transcribing
    val isTranscribing = transcribing != null

    // 上传中的文档草稿阻塞发送（Enter 与发送按钮一致），保证发送时 file_id 必然就绪。
    val uploadBlocking = params.attachmentUploadStates.values.any {
        it is DraftUploadState.Uploading || it is DraftUploadState.Failed
    }
    val trailingButton = when {
        params.isGenerating -> ComposerTrailingButton.Stop
        isTranscribing -> null
        (params.messageData.text.isNotBlank() || params.messageData.attachments.isNotEmpty()) &&
            !uploadBlocking ->
            ComposerTrailingButton.Send
        else -> null
    }

    val interactionSource = remember { MutableInteractionSource() }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(params.voiceErrorMessage) {
        val message = params.voiceErrorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        params.onVoiceErrorShown()
    }

    LaunchedEffect(Unit) {
        params.onExpandedChange(true)
    }

    Column(
        modifier = modifier.padding(
            start = 12.dp,
            end = 12.dp,
            top = 10.dp,
            bottom = 8.dp,
        ),
    ) {
        SnackbarHost(hostState = snackbarHostState)

        if (isTranscribing) {
            TranscribingContent(transcribing.mode)
        } else {
            AttachmentList(
                attachments = params.messageData.attachments,
                onRemoveAttachment = params.onRemoveAttachment,
                uploadStates = params.attachmentUploadStates,
                onRetryUpload = params.onRetryAttachmentUpload,
            )
            Box(modifier = Modifier.fillMaxWidth()) {
                BasicTextField(
                    modifier = Modifier
                        .focusRequester(focusRequester)
                        .fillMaxWidth()
                        .padding(
                            start = 6.dp,
                            end = 6.dp,
                            // 紧凑胶囊高度：底部留出 42.dp 容纳 40.dp 底栏操作行并保留适度呼吸间距
                            bottom = 42.dp,
                        )
                        .defaultMinSize(minHeight = 24.dp)
                        .onPreviewKeyEvent { event ->
                            // 物理键盘回车（无 Shift/Ctrl/Alt）触发发送；Shift+Enter 留给换行。
                            // 与"发送"按钮显隐规则一致：仅在有内容可发时触发。
                            val isBareEnter = event.type == KeyEventType.KeyDown &&
                                (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                                !event.isShiftPressed && !event.isCtrlPressed && !event.isAltPressed
                            val canSend = !params.isGenerating && !uploadBlocking &&
                                (params.messageData.text.isNotBlank() || params.messageData.attachments.isNotEmpty())
                            if (isBareEnter && canSend) {
                                params.onSendClick()
                                true
                            } else {
                                false
                            }
                        }
                        .testTag("chat_composer_text_field"),
                    value = params.messageData.text,
                    onValueChange = params.onTextChange,
                    enabled = !params.isGenerating,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { params.onSendClick() }),
                    textStyle = resolveTextFieldStyle(
                        interactionSource,
                        disabled = params.isGenerating,
                    ),
                    cursorBrush = SolidColor(OutlinedTextFieldDefaults.colors().cursorColor),
                    interactionSource = interactionSource,
                    maxLines = 6,
                    minLines = 1,
                    decorationBox = { innerTextField ->
                        TextInput(
                            modifier = Modifier.fillMaxWidth(),
                            text = params.messageData.text,
                            innerTextField = innerTextField,
                        )
                    },
                )

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (params.attachmentsEnabled) with(LocalChatAiComponentFactory.current) {
                        ComposerLeadingContent(
                            ComposerLeadingContentParams(
                                isGenerating = params.isGenerating,
                                configurationReady = params.configurationReady,
                                onAttachmentsClick = params.onAttachmentsClick,
                            ),
                        )
                    }

                    // 模型 chip 吃掉剩余空间并左对齐，窄屏时模型名省略；
                    // 权限 chip 靠右与语音、发送相邻，状态一眼可辨。
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        params.modelSelectorContent()
                    }

                    if (params.showToolChip) {
                        ToolAccessChip(
                            fullAccess = params.fullAccess,
                            enabled = !params.isGenerating && params.configurationReady,
                            onClick = params.onPermissionModeClick,
                        )
                    }

                    VoiceButton(
                        isGenerating = params.isGenerating,
                        isVoiceInputAvailable = params.isVoiceInputAvailable,
                        snackbarHostState = snackbarHostState,
                        onVoiceInputStart = params.onVoiceInputStart,
                    )
                    if (trailingButton != null) {
                        TrailingButton(
                            button = trailingButton,
                            onSendClick = params.onSendClick,
                            onStopClick = params.onStopClick,
                        )
                    } else {
                        params.onOpenVoice?.let { onOpenVoice ->
                            // 实时语音入口：在空闲态作为底部输入舱的主动作锚点（M3 FilledIconButton primary/onPrimary）。
                            FilledIconButton(
                                onClick = onOpenVoice,
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("chat_composer_voice_call"),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.GraphicEq,
                                    contentDescription = stringResource(R.string.voice_open_call),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    with(LocalChatAiComponentFactory.current) {
                        ComposerTrailingContent(
                            ComposerTrailingContentParams(isGenerating = params.isGenerating),
                        )
                    }
                }
            }
        }
    }
}

internal fun shouldClearComposerFocus(
    wasImeVisible: Boolean,
    isFocused: Boolean,
    previousImeBottom: Int,
    currentImeBottom: Int,
): Boolean = wasImeVisible && isFocused && currentImeBottom < previousImeBottom

internal fun shouldRestoreComposerFocus(
    wasRetainExpanded: Boolean,
    retainExpanded: Boolean,
): Boolean = wasRetainExpanded && !retainExpanded

internal fun shouldPerformPendingComposerFocusRestore(
    isPending: Boolean,
    imeBottom: Int,
): Boolean = isPending && imeBottom == 0

internal fun composerVerticalPadding(isExpanded: Boolean) = if (isExpanded) 8.dp else 4.dp

@Composable
internal fun TranscribingContent(mode: VoiceInputMode = VoiceInputMode.TRANSCRIBE) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp)
            .padding(horizontal = 16.dp)
            .testTag(VOICE_TRANSCRIBING_TEST_TAG),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            strokeWidth = 2.dp,
        )
        Text(
            text = stringResource(
                if (mode == VoiceInputMode.SEND) R.string.chat_voice_transcribing_and_sending
                else R.string.chat_voice_transcribing,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

internal const val VOICE_TRANSCRIBING_TEST_TAG = "voice_transcribing"

@Composable
private fun resolveTextFieldStyle(
    interactionSource: MutableInteractionSource,
    disabled: Boolean,
): TextStyle {
    val colors = OutlinedTextFieldDefaults.colors()
    val textStyle = LocalTextStyle.current
    val textColor = textStyle.color.takeOrElse {
        val focused = interactionSource.collectIsFocusedAsState().value
        when {
            disabled -> colors.disabledTextColor
            focused -> colors.focusedTextColor
            else -> colors.unfocusedTextColor
        }
    }
    return textStyle.merge(TextStyle(color = textColor))
}

@Composable
private fun AttachmentList(
    attachments: List<DraftAttachment>,
    onRemoveAttachment: (DraftAttachment) -> Unit,
) {
    if (attachments.isNotEmpty()) {
        AttachmentList(
            modifier = Modifier.fillMaxWidth(),
            attachments = attachments,
            onRemoveAttachment = onRemoveAttachment,
        )
    }
}

@Composable
private fun TextInput(
    modifier: Modifier,
    text: String,
    innerTextField: @Composable () -> Unit,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 3.dp),
        ) {
            if (text.isBlank()) {
                Text(
                    text = stringResource(R.string.stream_ai_compose_composer_input_placeholder),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            innerTextField()
        }
    }
}

@Composable
private fun VoiceButton(
    isGenerating: Boolean,
    isVoiceInputAvailable: Boolean,
    snackbarHostState: SnackbarHostState,
    onVoiceInputStart: () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    if (isGenerating) return

    val snackbarMessage = stringResource(R.string.stream_ai_compose_composer_mic_permission_message)
    val actionLabel = stringResource(R.string.stream_ai_compose_composer_mic_permission_action)
    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        if (isGranted) {
            onVoiceInputStart()
        } else {
            coroutineScope.launch {
                val result = snackbarHostState.showSnackbar(
                    message = snackbarMessage,
                    actionLabel = actionLabel,
                    withDismissAction = true,
                )
                if (result == SnackbarResult.ActionPerformed) {
                    context.openSettings()
                }
            }
        }
    }
    val onClick = {
        when {
            !isVoiceInputAvailable -> Unit
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.RECORD_AUDIO,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED -> onVoiceInputStart()
            else -> permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }
    with(LocalChatAiComponentFactory.current) {
        SpeechToTextButtonIdleContent(
            SpeechToTextButtonIdleContentParams(
                onClick = onClick,
                enabled = isVoiceInputAvailable,
            ),
        )
    }
}

private enum class ComposerTrailingButton { Send, Stop }

/**
 * 权限模式 chip：绿色表示请求批准，黄色表示完全批准，仅通过图标颜色呈现。
 * 点击直接打开权限模式抽屉。
 */
@Composable
private fun ToolAccessChip(
    fullAccess: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (fullAccess) ToolAccessFullColor else ToolAccessRequestColor
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(40.dp),
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = tint,
            disabledContentColor = tint.copy(alpha = 0.38f),
        ),
    ) {
        Icon(
            imageVector = Icons.Default.Security,
            contentDescription = stringResource(
                if (fullAccess) R.string.chat_permission_mode_full else R.string.chat_permission_mode_request,
            ),
            modifier = Modifier.size(18.dp),
        )
    }
}

// 权限状态独立于品牌强调色，避免主题切换改变用户约定的绿／黄含义。
private val ToolAccessRequestColor = Color(0xFF2E9B59)
private val ToolAccessFullColor = Color(0xFFE0AB00)

@Preview(name = "权限颜色 · 浅色", showBackground = true)
@Preview(name = "权限颜色 · 深色", showBackground = true, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ToolAccessChipPreview() {
    GimiTheme {
        Row {
            ToolAccessChip(fullAccess = false, enabled = true, onClick = {})
            ToolAccessChip(fullAccess = true, enabled = true, onClick = {})
            ToolAccessChip(fullAccess = false, enabled = false, onClick = {})
            ToolAccessChip(fullAccess = true, enabled = false, onClick = {})
        }
    }
}

@Composable
private fun TrailingButton(
    button: ComposerTrailingButton?,
    onSendClick: () -> Unit,
    onStopClick: () -> Unit,
) {
    when (button) {
        ComposerTrailingButton.Stop -> TrailingIconButton(
            icon = R.drawable.stream_ai_compose_ic_stop,
            contentDescription = stringResource(R.string.stream_ai_compose_composer_stop_button),
            testTag = "chat_composer_stop",
            onClick = onStopClick,
        )

        ComposerTrailingButton.Send -> TrailingIconButton(
            icon = R.drawable.stream_ai_compose_ic_send,
            contentDescription = stringResource(R.string.stream_ai_compose_composer_send_button),
            testTag = "chat_composer_send",
            onClick = onSendClick,
        )

        null -> Unit
    }
}

@Composable
private fun TrailingIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
) {
    // 实心圆用品牌蓝 primary/onPrimary：与语音录入行的取消、结束、发送胶囊保持同一套
    // 动作色，蓝色只承担这一个动作焦点，不再用墨色圆单独当锚点。
    FilledIconButton(
        onClick = onClick,
        modifier = Modifier
            .size(40.dp)
            .testTag(testTag),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
        )
    }
}

private fun Context.openSettings() {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", packageName, null)
    }
    startActivity(intent)
}

/**
 * 语音输入按钮空闲态的默认内容：麦克风图标按钮。
 * 保留 testTag 供布局测试断言。
 */
@Composable
internal fun DefaultIdleContent(onClick: () -> Unit, enabled: Boolean = true) {
    val colorScheme = MaterialTheme.colorScheme
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(40.dp)
            .testTag("chat_composer_microphone"),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = composerActionContainerColor(),
            contentColor = composerActionIconColor(colorScheme, enabled = true),
            disabledContainerColor = composerActionContainerColor(),
            disabledContentColor = composerActionIconColor(colorScheme, enabled = false),
        ),
    ) {
        Icon(
            painter = painterResource(R.drawable.stream_ai_compose_ic_mic),
            contentDescription = if (enabled) {
                stringResource(R.string.stream_ai_compose_speech_to_text_idle_button)
            } else {
                stringResource(R.string.chat_stt_configure_default_first)
            },
            tint = composerActionIconColor(colorScheme, enabled),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun DefaultComposerLeadingContentPreview() {
    GimiTheme {
        DefaultComposerLeadingContent(
            params = ComposerLeadingContentParams(
                isGenerating = false,
                onAttachmentsClick = {},
            ),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun DefaultComposerInputContentEmptyPreview() {
    GimiTheme {
        DefaultComposerInputContent(
            modifier = Modifier,
            params = ComposerInputContentParams(
                messageData = MessageData(),
                isGenerating = false,
                voiceInputState = VoiceInputUiState.Idle,
                isVoiceInputAvailable = true,
                voiceErrorMessage = null,
                onVoiceErrorShown = {},
                onTextChange = {},
                onRemoveAttachment = {},
                onSendClick = {},
                onStopClick = {},
                onVoiceInputStart = {},
                onOpenVoice = {},
            ),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun DefaultComposerInputContentFilledPreview() {
    GimiTheme {
        DefaultComposerInputContent(
            modifier = Modifier,
            params = ComposerInputContentParams(
                messageData = MessageData(
                    text = "帮我总结一下今天的工作计划",
                    attachments = listOf(
                        DraftAttachment("1", "notes.pdf", "application/pdf", 1024, AttachmentCategory.DOCUMENT),
                    ),
                ),
                isGenerating = false,
                voiceInputState = VoiceInputUiState.Idle,
                isVoiceInputAvailable = true,
                voiceErrorMessage = null,
                onVoiceErrorShown = {},
                onTextChange = {},
                onRemoveAttachment = {},
                onSendClick = {},
                onStopClick = {},
                onVoiceInputStart = {},
                onOpenVoice = {},
            ),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun DefaultComposerInputContentTranscribingPreview() {
    GimiTheme {
        DefaultComposerInputContent(
            modifier = Modifier,
            params = ComposerInputContentParams(
                messageData = MessageData(),
                isGenerating = false,
                voiceInputState = VoiceInputUiState.Transcribing(),
                isVoiceInputAvailable = true,
                voiceErrorMessage = null,
                onVoiceErrorShown = {},
                onTextChange = {},
                onRemoveAttachment = {},
                onSendClick = {},
                onStopClick = {},
                onVoiceInputStart = {},
                onOpenVoice = {},
            ),
        )
    }
}

@Preview(name = "转写并发送 · 居中", showBackground = true, widthDp = 360)
@Preview(name = "转写并发送 · 深色", showBackground = true, widthDp = 360, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun TranscribingAndSendingContentPreview() {
    GimiTheme {
        androidx.compose.material3.Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
            color = chatCapsuleColor(),
        ) {
            TranscribingContent(VoiceInputMode.SEND)
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun DefaultIdleContentPreview() {
    GimiTheme {
        DefaultIdleContent(
            onClick = {},
            enabled = true,
        )
    }
}
