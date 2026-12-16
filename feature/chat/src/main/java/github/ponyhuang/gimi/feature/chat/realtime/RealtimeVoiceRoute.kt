package github.ponyhuang.gimi.feature.chat.realtime

import github.ponyhuang.gimi.feature.chat.requiresVendorUpload
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import github.ponyhuang.gimi.domain.voice.repository.RealtimeVoiceFailure
import github.ponyhuang.gimi.domain.conversation.model.AttachmentCategory
import github.ponyhuang.gimi.domain.voice.repository.VoiceConfigField
import github.ponyhuang.gimi.domain.voice.repository.VoiceConversationStyle
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.feature.chat.ChatComposer
import github.ponyhuang.gimi.feature.chat.R
import github.ponyhuang.gimi.feature.chat.openChatDocument

/**
 * 权限和 Android 副作用只在入口处理；无状态页面不接触模型副作用。
 * 懒启动：进入页面不占用麦克风，「开始通话」按钮触发权限确认后才真正 start；
 * 挂断只结束会话并留在待启动状态，通话进行中禁止直接退出，须先挂断关闭通话后才能回聊天（系统后台切换仍由前台服务维持通话）。
 * 配置编辑的确认与通知都在这里承载：应用结果经 Toast 反馈。
 */
@Composable
fun RealtimeVoiceRoute(
    conversationId: String,
    selection: ModelSelection?,
    conversationTitle: String,
    roleChips: (@Composable () -> Unit)? = null,
    active: Boolean = true,
    isVisible: Boolean = active,
    transitionProgress: Float = 1f,
    onDismiss: () -> Unit,
    drawerOpen: Boolean = false,
) {
    val viewModel: RealtimeVoiceViewModel = hiltViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var leaving by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var wasEditing by remember { mutableStateOf(false) }
    // 路由常驻时每次重新进入语音页需复位 leaving 标记。
    LaunchedEffect(active) {
        if (active) leaving = false
    }
    LaunchedEffect(active, state.composer.editing) {
        if (active && state.composer.editing) {
            wasEditing = true
            keyboard?.show()
        } else if (wasEditing) {
            wasEditing = false
            keyboard?.hide()
            focus.clearFocus()
        }
    }
    var presentedState by remember { mutableStateOf(state) }
    // 退场期间保留最后一帧，防止挂断清理产生的 Closed/空字幕闪成“连接中”。
    // 进入动画第一帧即同步最新状态，消除动画结束瞬间才刷新的状态跳变。
    val currentPresentation = state.copy(conversationTitle = conversationTitle)
    SideEffect { if (active && !leaving) presentedState = currentPresentation }
    // 进入页面立即登记会话绑定参数（对话覆盖按它观察，启动时按它绑定），不等待入场动画结束。
    LaunchedEffect(viewModel, active, conversationId, selection, conversationTitle) {
        if (active) viewModel.prepare(conversationId, selection, conversationTitle, VoiceConversationStyle.CHATBOT)
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uploadedFilesRefreshing by viewModel.uploadedFilesRefreshing.collectAsStateWithLifecycle()
    val routeActive by rememberUpdatedState(active)
    LaunchedEffect(viewModel) {
        viewModel.inputNotices.collect { (revision, error) ->
            if (error != null) {
                // 页面不可见时不弹 Toast，但通知仍要消费，否则回到前台会重放旧错误。
                if (routeActive) {
                    val message = when (error) {
                        VoiceComposerError.StartCall -> R.string.voice_input_start_first
                        VoiceComposerError.Unavailable -> R.string.voice_input_unavailable
                        VoiceComposerError.Unsupported -> R.string.voice_input_unsupported
                        VoiceComposerError.Attachment -> R.string.voice_input_attachment_error
                        VoiceComposerError.Submit -> R.string.voice_input_submit_error
                        VoiceComposerError.UploadedFilesRefresh -> R.string.chat_uploaded_files_refresh_failed
                        VoiceComposerError.UploadedFileDelete -> R.string.chat_uploaded_file_delete_failed
                    }
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
                viewModel.consumeInputNotice(revision)
            }
        }
    }
    LaunchedEffect(state.voice.failure, state.voice.failureNotice) {
        val notice = state.voice.failureNotice
        if (notice != null && !viewModel.consumeVoiceFailure(notice)) return@LaunchedEffect
        if (!active) return@LaunchedEffect
        val error = notice?.requestError
        if (error != null) {
            val message = listOfNotNull(
                error.httpStatus?.let { context.getString(R.string.voice_request_http_status, it) },
                error.code,
                error.httpStatus?.let {
                    context.getString(if (it < 500) R.string.voice_request_client_error else R.string.voice_request_server_error)
                },
                error.message,
            ).joinToString(" · ")
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }
        val message = when (state.voice.failure) {
            RealtimeVoiceFailure.Configuration -> R.string.voice_configuration_error
            RealtimeVoiceFailure.Microphone -> R.string.voice_microphone_error
            RealtimeVoiceFailure.AudioProcessing -> R.string.voice_audio_error
            RealtimeVoiceFailure.Recognition -> R.string.voice_recognition_error
            RealtimeVoiceFailure.Generation -> R.string.voice_generation_error
            RealtimeVoiceFailure.Synthesis, RealtimeVoiceFailure.Playback -> R.string.voice_synthesis_error
            RealtimeVoiceFailure.Persistence -> R.string.voice_save_caption
            RealtimeVoiceFailure.ConversationBusy -> R.string.voice_conversation_busy
            null -> null
        }
        if (message != null) Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }
    LaunchedEffect(state.voice.reconnectNotice) {
        if (state.voice.reconnectNotice && active) Toast.makeText(context, R.string.voice_reconnect_notice, Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(state.voice.toolNotice) {
        state.voice.toolNotice?.takeIf { active }?.let { name ->
            Toast.makeText(context, context.getString(R.string.voice_tool_running, name), Toast.LENGTH_SHORT).show()
        }
    }
    val permissionMessage = stringResource(R.string.voice_permission)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && active) viewModel.startCall() else if (active) {
            // 拒绝权限时停留在待启动页面，用户可再次点「开始通话」重试。
            Toast.makeText(context, permissionMessage, Toast.LENGTH_SHORT).show()
        }
    }
    val startCall = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            viewModel.startCall()
        } else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    // 配置校验与保存失败时提示用户。
    val conflictMessage = stringResource(R.string.voice_apply_conflict)
    val missingMessage = stringResource(R.string.voice_apply_missing)
    val voiceModelMissingMessage = stringResource(R.string.voice_quick_voice_no_model)
    val noConversationMessage = stringResource(R.string.voice_config_no_conversation)
    LaunchedEffect(viewModel) {
        viewModel.configNotices.collect { (revision, notice) ->
            if (notice != null) {
                // 通知与页面可见性解耦：不可见时也要消费，避免回前台重放旧提示。
                if (routeActive) {
                    val message = when (notice) {
                        RealtimeVoiceViewModel.ConfigNotice.Problem.Conflict -> conflictMessage
                        RealtimeVoiceViewModel.ConfigNotice.Problem.MissingRequired -> missingMessage
                        RealtimeVoiceViewModel.ConfigNotice.Problem.VoiceModelMissing -> voiceModelMissingMessage
                        is RealtimeVoiceViewModel.ConfigNotice.SaveFailed -> {
                            val names = notice.fields.map { context.getString(it.settingsLabelRes()) }.distinct()
                            context.getString(R.string.voice_config_save_failed, names.joinToString(" / "))
                        }
                        RealtimeVoiceViewModel.ConfigNotice.Problem.NoConversation -> noConversationMessage
                    }
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
                viewModel.consumeConfigNotice(revision)
            }
        }
    }
    // 无法解析的已存配置被重建：从 0 起比较，冷启动读取时已产生的重建也要提示；
    // 提示后让仓库清零计数，重进页面不会重复弹 Toast。
    val rebuiltMessage = stringResource(R.string.voice_config_rebuilt)
    LaunchedEffect(viewModel) {
        var seen = 0
        viewModel.configRebuiltRevisions.collect { count ->
            if (count > seen && routeActive) {
                Toast.makeText(context, rebuiltMessage, Toast.LENGTH_SHORT).show()
                viewModel.acknowledgeConfigRebuilt()
            }
            seen = count
        }
    }
    val routing = state.voice.audioRouting
    val currentDeviceName = voiceAudioDeviceName(routing.devices.firstOrNull { it.id == routing.currentDeviceId })
    val routingMessage = stringResource(
        if (routing.selectionFailed) R.string.voice_device_failed else R.string.voice_device_disconnected,
        currentDeviceName,
    )
    // revision 持久在控制器状态里：以进入本组合时的 revision 为基线，
    // 只提示之后新发生的路由事件，避免重进页面重放历史 Toast。
    val shownNoticeRevision = remember { routing.noticeRevision }
    LaunchedEffect(routing.noticeRevision) {
        if (routing.noticeRevision != shownNoticeRevision) Toast.makeText(context, routingMessage, Toast.LENGTH_SHORT).show()
    }
    // 系统返回与右胶囊「回聊天」同义：通话中须先挂断才能退出；若已展开文字输入框则先收起输入框。
    val leavePage = {
        if (!leaving) {
            presentedState = state
            leaving = true
            onDismiss()
            viewModel.end()
        }
    }
    val backToChat = {
        when (resolveVoiceBackAction(state)) {
            VoiceBackAction.Ignore -> Unit
            VoiceBackAction.CloseInput -> viewModel.closeInput()
            VoiceBackAction.BlockWhileActive -> {
                Toast.makeText(context, R.string.voice_exit_after_hangup, Toast.LENGTH_SHORT).show()
            }
            VoiceBackAction.ConfirmDiscard -> confirmDiscard = true
            VoiceBackAction.LeavePage -> leavePage()
        }
    }
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text(stringResource(R.string.voice_input_discard_title)) },
        text = { Text(stringResource(R.string.voice_input_discard_message)) },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; leavePage() }) {
            Text(stringResource(R.string.voice_input_discard))
        } },
        dismissButton = { TextButton(onClick = {
            confirmDiscard = false
            // 挂断后残留草稿时通话未启动：保留草稿留在待启动页即可，
            // 此时 editInput 会走「先开始通话」拒绝路径，误报错误 Toast。
            if (state.active) viewModel.editInput()
        }) {
            Text(stringResource(R.string.voice_input_keep))
        } },
    )
    // 主按钮挂断只是关闭会话：留在语音页回到待启动状态，不返回聊天列表。
    val hangUp = {
        if (state.composer.draft.text.isNotBlank() || state.composer.draft.attachments.isNotEmpty()) {
            Toast.makeText(context, R.string.voice_input_draft_saved, Toast.LENGTH_SHORT).show()
        }
        viewModel.end()
    }
    BackHandler(enabled = active && !drawerOpen) { backToChat() }
    // 展示快照（含退场冻结帧）同时决定主按钮状态，避免离场动画期间闪回「开始通话」。
    val presented = if (active && !leaving) currentPresentation else presentedState
    RealtimeVoiceScreen(
        uiState = presented,
        started = presented.active,
        onStartCall = startCall,
        roleChips = roleChips,
        onSelectPipeline = viewModel::selectPipeline,
        onSelectFieldModel = viewModel::selectFieldModel,
        onSelectVoice = viewModel::selectPipelineVoice,
        onAddCustomVoice = viewModel::addCustomVoice,
        onDeleteCustomVoice = viewModel::deleteCustomVoice,
        onOpenVoiceSettings = viewModel::openVoiceSettings,
        onCloseVoiceSettings = viewModel::closeVoiceSettings,
        onToggleMute = viewModel::toggleMute,
        onRetry = viewModel::retry,
        onEnd = hangUp,
        onBack = backToChat,
        onEditInput = viewModel::editInput,
        onOpenDocument = { attachment ->
            scope.openChatDocument(context, attachment) {
                viewModel.openVendorDocument(attachment)
            }
        },
        transitionProgress = transitionProgress,
        isVisible = isVisible,
        composerContent = {
            val composer = presented.composer
            val uploadPending = composer.fileUploadEnabled && composer.draft.attachments.any {
                it.requiresVendorUpload(composer.vendorTemplateId) && !it.isVendorUploaded
            }
            val sendEnabled = presented.active && !presented.switching && !uploadPending &&
                (composer.draft.text.isNotBlank() || composer.draft.attachments.isNotEmpty())
            ChatComposer(
                onSendClick = viewModel::submitInput,
                onStopClick = {}, isGenerating = composer.submitting,
                messageData = composer.draft, onMessageDataChange = viewModel::updateDraft,
                attachmentCapabilities = composer.capabilities,
                addToChatState = github.ponyhuang.gimi.feature.chat.ChatAddToChatState(
                    vendorTemplateId = composer.vendorTemplateId,
                ),
                attachmentUploadStates = composer.uploads,
                isFileUploadEnabled = composer.fileUploadEnabled,
                onRetryAttachmentUpload = viewModel::uploadDocument,
                onDocumentDraftImported = viewModel::uploadDocument,
                uploadedFiles = composer.uploadedFiles,
                onAttachUploadedFile = viewModel::attachUploadedFile,
                onUploadedFileDelete = viewModel::deleteUploadedFile,
                onRefreshUploadedFiles = viewModel::refreshUploadedFiles,
                isRefreshingUploadedFiles = uploadedFilesRefreshing,
                retainExpanded = true, embedded = true,
                inputContent = { params -> VoiceComposerInput(params, sendEnabled, viewModel::closeInput) },
            )
        },
    )
}

private fun VoiceConfigField.settingsLabelRes(): Int = when (this) {
    VoiceConfigField.PIPELINE -> R.string.voice_settings_entry
    VoiceConfigField.CASCADED_RECOGNITION_MODEL -> R.string.voice_settings_stt_model
    VoiceConfigField.CASCADED_SYNTHESIS_MODEL, VoiceConfigField.SEMI_CASCADED_SYNTHESIS_MODEL -> R.string.voice_settings_tts_model
    VoiceConfigField.SEMI_CASCADED_UNDERSTANDING_MODEL -> R.string.voice_settings_understanding_model
    VoiceConfigField.REALTIME_MODEL -> R.string.voice_settings_realtime_model
    VoiceConfigField.CASCADED_VOICE, VoiceConfigField.SEMI_CASCADED_VOICE -> R.string.voice_settings_tts_voice
    VoiceConfigField.REALTIME_VOICE -> R.string.voice_settings_realtime_voice
}

/** 语音页返回/退出动作判定结果。 */
internal enum class VoiceBackAction {
    Ignore,
    CloseInput,
    BlockWhileActive,
    ConfirmDiscard,
    LeavePage,
}

/**
 * 统一判定语音页的退出按钮与系统返回手势行为：
 * 1. 手动文字输入正在提交或通话挂断资源正在释放时忽略；
 * 2. 文字编辑框展开时优先收起编辑框；
 * 3. 通话进行中（含连接中与模式切换中）禁止退出并提示先结束通话；
 * 4. 待机态存在未发送草稿时先弹丢弃确认，否则离开语音页返回聊天。
 */
internal fun resolveVoiceBackAction(state: RealtimeVoiceUiState): VoiceBackAction = when {
    state.composer.submitting -> VoiceBackAction.Ignore
    state.composer.editing -> VoiceBackAction.CloseInput
    state.ending -> VoiceBackAction.Ignore
    !state.isVoiceExitEnabled() -> VoiceBackAction.BlockWhileActive
    state.composer.draft.text.isNotBlank() || state.composer.draft.attachments.isNotEmpty() ->
        VoiceBackAction.ConfirmDiscard
    else -> VoiceBackAction.LeavePage
}
