package github.ponyhuang.gimi.feature.chat.a2ui.components

import android.content.Context
import android.content.res.Configuration
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.a2ui.compose.runtime.A2uiComponentProperties
import androidx.a2ui.compose.runtime.A2uiComponentScope
import androidx.a2ui.compose.runtime.A2uiProperty
import androidx.a2ui.compose.ui.A2uiComponent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import github.ponyhuang.gimi.core.storage.AndroidAppDirectoryResolver
import github.ponyhuang.gimi.core.storage.workspaceDirectorySpec
import github.ponyhuang.gimi.domain.modelcatalog.model.QwenVoiceCloning
import github.ponyhuang.gimi.feature.chat.R
import github.ponyhuang.gimi.ui.components.GimiSwitch
import github.ponyhuang.gimi.ui.theme.GimiTheme
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 音色克隆卡片的本地音频文件校验结果。
 *
 * @property isValid 是否通过格式、体积与时长校验。
 * @property errorReason 未通过时的归因类别（预览与 UI 据此映射本地化提示）。
 */
internal data class VoiceCloneAudioValidation(
    val isValid: Boolean,
    val errorReason: AudioValidationError? = null,
)

internal enum class AudioValidationError {
    FORMAT,
    SIZE,
    DURATION,
}

/**
 * 音色克隆卡片当前绑定的表单数据快照。
 *
 * @property voiceId MiniMax 自定义音色 ID 或千问的音色前缀。
 * @property audioPath 共享工作区内主待复刻音频绝对路径。
 * @property audioName 主音频展示文件名。
 * @property audioDurationSeconds 主音频时长（秒）。
 * @property audioSizeBytes 主音频字节大小。
 * @property previewText 可选试听合成文本（不超过 1000 字符）。
 * @property previewModel MiniMax 试听模型或千问绑定的目标模型。
 * @property promptAudioPath 共享工作区内示例音频绝对路径（小于 8 秒）。
 * @property promptAudioName 示例音频展示文件名。
 * @property promptAudioDurationSeconds 示例音频时长（秒）。
 * @property promptAudioSizeBytes 示例音频字节大小。
 * @property promptText 示例音频对应文本。
 * @property noiseReduction 是否开启降噪。
 * @property volumeNormalization 是否开启音量归一化。
 * @property languageBoost 可选语种增强。
 * @property submitted 是否已提交当前卡片表单。
 */
internal data class VoiceCloneFormState(
    val voiceId: String = "",
    val audioPath: String = "",
    val audioName: String = "",
    val audioDurationSeconds: Double = 0.0,
    val audioSizeBytes: Long = 0L,
    val previewText: String = "",
    val previewModel: String = DEFAULT_VOICE_CLONE_PREVIEW_MODEL,
    val promptAudioPath: String = "",
    val promptAudioName: String = "",
    val promptAudioDurationSeconds: Double = 0.0,
    val promptAudioSizeBytes: Long = 0L,
    val promptText: String = "",
    val noiseReduction: Boolean = false,
    val volumeNormalization: Boolean = false,
    val languageBoost: String = "",
    val submitted: Boolean = false,
)

/**
 * 已校验并复制进入应用共享工作区的音频文件元数据。
 *
 * @property path 工作区内的绝对文件路径。
 * @property displayName 原始展示文件名。
 * @property durationSeconds 探测得到的时长（秒，保留一位小数）。
 * @property sizeBytes 文件字节大小。
 */
private data class ImportedWorkspaceAudio(
    val path: String,
    val displayName: String,
    val durationSeconds: Double,
    val sizeBytes: Long,
)

/**
 * MiniMax 和千问音色复刻共用的交互表单卡片（`VoiceCloneCard`）。
 *
 * 允许在卡片内选择本地 `mp3 / m4a / wav` 音频归档至共享工作区，立即校验时长与大小，
 * MiniMax 使用自定义音色 ID，千问使用音色前缀和绑定的目标模型。确认后通过
 * `A2uiInteraction` 向主 Agent 提交对应厂商的复刻参数。
 */
internal object ChatVoiceCloneCard : A2uiComponent {
    override val name = "VoiceCloneCard"
    override val description =
        "Interactive MiniMax or Qwen-Audio voice cloning form with local audio file validation and optional preview text."

    private val providerProp = A2uiProperty.dynamicString(key = "provider")
    private val voiceIdProp = A2uiProperty.dynamicString(key = "voiceId")
    private val audioPathProp = A2uiProperty.dynamicString(key = "audioPath")
    private val audioNameProp = A2uiProperty.dynamicString(key = "audioName")
    private val audioDurationProp = A2uiProperty.dynamicNumber(key = "audioDurationSeconds")
    private val audioSizeProp = A2uiProperty.dynamicNumber(key = "audioSizeBytes")
    private val previewTextProp = A2uiProperty.dynamicString(key = "previewText")
    private val previewModelProp = A2uiProperty.dynamicString(key = "previewModel")
    private val promptAudioPathProp = A2uiProperty.dynamicString(key = "promptAudioPath")
    private val promptAudioNameProp = A2uiProperty.dynamicString(key = "promptAudioName")
    private val promptAudioDurationProp = A2uiProperty.dynamicNumber(key = "promptAudioDurationSeconds")
    private val promptAudioSizeProp = A2uiProperty.dynamicNumber(key = "promptAudioSizeBytes")
    private val promptTextProp = A2uiProperty.dynamicString(key = "promptText")
    private val noiseReductionProp = A2uiProperty.dynamicBoolean(key = "noiseReduction")
    private val volumeNormalizationProp = A2uiProperty.dynamicBoolean(key = "volumeNormalization")
    private val languageBoostProp = A2uiProperty.dynamicString(key = "languageBoost")
    private val submittedProp = A2uiProperty.dynamicBoolean(key = "submitted")

    override val properties: List<A2uiProperty<*>> = listOf(
        providerProp,
        voiceIdProp,
        audioPathProp,
        audioNameProp,
        audioDurationProp,
        audioSizeProp,
        previewTextProp,
        previewModelProp,
        promptAudioPathProp,
        promptAudioNameProp,
        promptAudioDurationProp,
        promptAudioSizeProp,
        promptTextProp,
        noiseReductionProp,
        volumeNormalizationProp,
        languageBoostProp,
        submittedProp,
    )

    @Composable
    override fun A2uiComponentScope.isReady(properties: A2uiComponentProperties): Boolean = true

    @Composable
    override fun A2uiComponentScope.Content(
        properties: A2uiComponentProperties,
        modifier: Modifier,
    ) {
        val isQwen = properties.bind(providerProp) == "qwen"
        val state = VoiceCloneFormState(
            voiceId = properties.bind(voiceIdProp).orEmpty(),
            audioPath = properties.bind(audioPathProp).orEmpty(),
            audioName = properties.bind(audioNameProp).orEmpty(),
            audioDurationSeconds = properties.bind(audioDurationProp)?.toDouble() ?: 0.0,
            audioSizeBytes = properties.bind(audioSizeProp)?.toLong() ?: 0L,
            previewText = properties.bind(previewTextProp).orEmpty(),
            previewModel = properties.bind(previewModelProp)?.takeIf(String::isNotBlank)
                ?: if (isQwen) QwenVoiceCloning.DEFAULT_MODEL else DEFAULT_VOICE_CLONE_PREVIEW_MODEL,
            promptAudioPath = properties.bind(promptAudioPathProp).orEmpty(),
            promptAudioName = properties.bind(promptAudioNameProp).orEmpty(),
            promptAudioDurationSeconds = properties.bind(promptAudioDurationProp)?.toDouble() ?: 0.0,
            promptAudioSizeBytes = properties.bind(promptAudioSizeProp)?.toLong() ?: 0L,
            promptText = properties.bind(promptTextProp).orEmpty(),
            noiseReduction = properties.bind(noiseReductionProp) ?: false,
            volumeNormalization = properties.bind(volumeNormalizationProp) ?: false,
            languageBoost = properties.bind(languageBoostProp).orEmpty(),
            submitted = properties.bind(submittedProp) ?: false,
        )

        val updateVoiceId = properties.bindUpdater(voiceIdProp)
        val updateAudioPath = properties.bindUpdater(audioPathProp)
        val updateAudioName = properties.bindUpdater(audioNameProp)
        val updateAudioDuration = properties.bindUpdater(audioDurationProp)
        val updateAudioSize = properties.bindUpdater(audioSizeProp)
        val updatePreviewText = properties.bindUpdater(previewTextProp)
        val updatePreviewModel = properties.bindUpdater(previewModelProp)
        val updatePromptAudioPath = properties.bindUpdater(promptAudioPathProp)
        val updatePromptAudioName = properties.bindUpdater(promptAudioNameProp)
        val updatePromptAudioDuration = properties.bindUpdater(promptAudioDurationProp)
        val updatePromptAudioSize = properties.bindUpdater(promptAudioSizeProp)
        val updatePromptText = properties.bindUpdater(promptTextProp)
        val updateNoiseReduction = properties.bindUpdater(noiseReductionProp)
        val updateVolumeNormalization = properties.bindUpdater(volumeNormalizationProp)
        val updateLanguageBoost = properties.bindUpdater(languageBoostProp)
        val updateSubmitted = properties.bindUpdater(submittedProp)

        VoiceCloneCard(
            state = state,
            modifier = modifier,
            isQwen = isQwen,
            onVoiceIdChange = { updateVoiceId?.invoke(it) },
            onMainAudioChange = { path, name, durationSec, sizeBytes ->
                updateAudioPath?.invoke(path)
                updateAudioName?.invoke(name)
                updateAudioDuration?.invoke(durationSec)
                updateAudioSize?.invoke(sizeBytes.toDouble())
            },
            onPreviewTextChange = { updatePreviewText?.invoke(it) },
            onPreviewModelChange = { updatePreviewModel?.invoke(it) },
            onPromptAudioChange = { path, name, durationSec, sizeBytes ->
                updatePromptAudioPath?.invoke(path)
                updatePromptAudioName?.invoke(name)
                updatePromptAudioDuration?.invoke(durationSec)
                updatePromptAudioSize?.invoke(sizeBytes.toDouble())
            },
            onPromptTextChange = { updatePromptText?.invoke(it) },
            onNoiseReductionChange = { updateNoiseReduction?.invoke(it) },
            onVolumeNormalizationChange = { updateVolumeNormalization?.invoke(it) },
            onLanguageBoostChange = { updateLanguageBoost?.invoke(it) },
            onSubmit = { submittedState ->
                updateSubmitted?.invoke(true)
                val contextPayload = buildMap<String, Any> {
                    put("audio_path", submittedState.audioPath)
                    if (isQwen) {
                        put("prefix", submittedState.voiceId.trim())
                        put("target_model", submittedState.previewModel)
                        if (submittedState.previewModel in QwenVoiceCloning.ttsModels &&
                            submittedState.previewText.isNotBlank()
                        ) {
                            put("preview_text", submittedState.previewText.trim())
                        }
                        return@buildMap
                    }
                    put("voice_id", submittedState.voiceId.trim())
                    if (submittedState.previewText.isNotBlank()) {
                        put("preview_text", submittedState.previewText.trim())
                        put("preview_model", submittedState.previewModel)
                    }
                    if (submittedState.promptAudioPath.isNotBlank() && submittedState.promptText.isNotBlank()) {
                        put("prompt_audio_path", submittedState.promptAudioPath)
                        put("prompt_text", submittedState.promptText.trim())
                    }
                    put("need_noise_reduction", submittedState.noiseReduction)
                    put("need_volume_normalization", submittedState.volumeNormalization)
                    if (submittedState.languageBoost.isNotBlank()) {
                        put("language_boost", submittedState.languageBoost)
                    }
                }
                dispatchAction(
                    mapOf(
                        "event" to mapOf(
                            "name" to if (isQwen) "submit_qwen_voice_clone" else SUBMIT_EVENT_NAME,
                            "context" to contextPayload,
                        ),
                    ),
                )
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VoiceCloneCard(
    state: VoiceCloneFormState,
    modifier: Modifier = Modifier,
    isQwen: Boolean = false,
    initialAdvancedExpanded: Boolean = false,
    initialMainAudioError: String? = null,
    onVoiceIdChange: (String) -> Unit = {},
    onMainAudioChange: (path: String, name: String, durationSeconds: Double, sizeBytes: Long) -> Unit = { _, _, _, _ -> },
    onPreviewTextChange: (String) -> Unit = {},
    onPreviewModelChange: (String) -> Unit = {},
    onPromptAudioChange: (path: String, name: String, durationSeconds: Double, sizeBytes: Long) -> Unit = { _, _, _, _ -> },
    onPromptTextChange: (String) -> Unit = {},
    onNoiseReductionChange: (Boolean) -> Unit = {},
    onVolumeNormalizationChange: (Boolean) -> Unit = {},
    onLanguageBoostChange: (String) -> Unit = {},
    onSubmit: (VoiceCloneFormState) -> Unit = {},
) {
    val context = LocalContext.current
    val isPreview = LocalInspectionMode.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    val hasInitialAdvanced = initialAdvancedExpanded ||
        state.promptAudioPath.isNotBlank() ||
        state.promptText.isNotBlank() ||
        state.noiseReduction ||
        state.volumeNormalization ||
        state.languageBoost.isNotBlank()

    var advancedExpanded by rememberSaveable { mutableStateOf(hasInitialAdvanced) }
    var mainAudioError by rememberSaveable { mutableStateOf(initialMainAudioError) }
    var promptAudioError by rememberSaveable { mutableStateOf<String?>(null) }
    var importingTarget by remember { mutableStateOf<String?>(null) }
    var playingTarget by remember { mutableStateOf<String?>(null) }

    val mainFormatErr = stringResource(R.string.chat_a2ui_voice_clone_err_format)
    val mainSizeErr = stringResource(
        if (isQwen) R.string.chat_a2ui_qwen_voice_clone_err_size else R.string.chat_a2ui_voice_clone_err_size,
    )
    val mainDurationErr = stringResource(
        if (isQwen) R.string.chat_a2ui_qwen_voice_clone_err_duration else R.string.chat_a2ui_voice_clone_err_main_duration,
    )
    val promptDurationErr = stringResource(R.string.chat_a2ui_voice_clone_err_prompt_duration)
    val readFailedErr = stringResource(R.string.chat_a2ui_voice_clone_err_read)

    val player = remember(isPreview) {
        if (isPreview) null else ExoPlayer.Builder(context.applicationContext).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true,
            )
        }
    }

    DisposableEffect(player) {
        if (player == null) return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    playingTarget = null
                    player.seekTo(0)
                    player.pause()
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    fun stopPlayback() {
        playingTarget = null
        player?.pause()
    }

    fun togglePlayback(target: String, path: String) {
        val exo = player ?: return
        if (path.isBlank()) return
        if (playingTarget == target && exo.isPlaying) {
            stopPlayback()
            return
        }
        val file = File(path)
        if (!file.isFile) return
        exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        exo.prepare()
        exo.playWhenReady = true
        playingTarget = target
    }

    val mainPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        stopPlayback()
        importingTarget = TARGET_MAIN
        mainAudioError = null
        scope.launch {
            val outcome = importAndValidateWorkspaceAudio(
                context = context,
                uri = uri,
                isPrompt = false,
                isQwen = isQwen,
                formatErr = mainFormatErr,
                sizeErr = mainSizeErr,
                durationErr = mainDurationErr,
                readErr = readFailedErr,
            )
            importingTarget = null
            outcome.onSuccess { audio ->
                onMainAudioChange(audio.path, audio.displayName, audio.durationSeconds, audio.sizeBytes)
            }.onFailure { err ->
                mainAudioError = err.message ?: readFailedErr
            }
        }
    }

    val promptPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        stopPlayback()
        importingTarget = TARGET_PROMPT
        promptAudioError = null
        scope.launch {
            val outcome = importAndValidateWorkspaceAudio(
                context = context,
                uri = uri,
                isPrompt = true,
                formatErr = mainFormatErr,
                sizeErr = mainSizeErr,
                durationErr = promptDurationErr,
                readErr = readFailedErr,
            )
            importingTarget = null
            outcome.onSuccess { audio ->
                onPromptAudioChange(audio.path, audio.displayName, audio.durationSeconds, audio.sizeBytes)
            }.onFailure { err ->
                promptAudioError = err.message ?: readFailedErr
            }
        }
    }

    val trimmedVoiceId = state.voiceId.trim()
    val voiceIdValid = if (isQwen) QwenVoiceCloning.isValidPrefix(trimmedVoiceId) else isValidMinimaxVoiceId(trimmedVoiceId)
    val showVoiceIdError = trimmedVoiceId.isNotEmpty() && !voiceIdValid
    val canPreview = !isQwen || state.previewModel in QwenVoiceCloning.ttsModels
    val maxPreviewLength = if (isQwen) QwenVoiceCloning.MAX_PREVIEW_TEXT_LENGTH else MAX_PREVIEW_TEXT_LENGTH
    val previewTooLong = canPreview && state.previewText.trim().length > maxPreviewLength
    val promptPairValid = isQwen || validateClonePromptPair(state.promptAudioPath, state.promptText)
    val canSubmit = !state.submitted &&
        importingTarget == null &&
        state.audioPath.isNotBlank() &&
        voiceIdValid &&
        (!isQwen || state.previewModel in QwenVoiceCloning.targetModels) &&
        !previewTooLong &&
        promptPairValid

    Surface(
        modifier = modifier.a2uiCardWidth().fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 标题栏与提交状态徽标
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(colors.secondaryContainer, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = colors.onSecondaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(
                                if (isQwen) R.string.chat_a2ui_qwen_voice_clone_title else R.string.chat_a2ui_voice_clone_title,
                            ),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.onSurface,
                        )
                        Text(
                            text = stringResource(
                                if (isQwen) R.string.chat_a2ui_qwen_voice_clone_subtitle else R.string.chat_a2ui_voice_clone_subtitle,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                if (state.submitted) {
                    M3TonalBadge(
                        text = stringResource(R.string.chat_a2ui_voice_clone_submitted_badge),
                        tone = "success",
                    )
                }
            }

            // 1. 主音频文件选择区
            AudioPickerField(
                label = stringResource(R.string.chat_a2ui_voice_clone_main_audio_label),
                hint = stringResource(
                    if (isQwen) R.string.chat_a2ui_qwen_voice_clone_audio_hint else R.string.chat_a2ui_voice_clone_main_audio_hint,
                ),
                path = state.audioPath,
                name = state.audioName,
                durationSeconds = state.audioDurationSeconds,
                sizeBytes = state.audioSizeBytes,
                isImporting = importingTarget == TARGET_MAIN,
                isPlaying = playingTarget == TARGET_MAIN,
                enabled = !state.submitted && importingTarget == null,
                errorText = mainAudioError,
                onPick = { mainPicker.launch(AUDIO_PICKER_MIME_TYPES) },
                onTogglePlay = { togglePlayback(TARGET_MAIN, state.audioPath) },
                onClear = {
                    if (playingTarget == TARGET_MAIN) stopPlayback()
                    mainAudioError = null
                    onMainAudioChange("", "", 0.0, 0L)
                },
            )

            // 2. voice_id 输入与随机生成
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = state.voiceId,
                    onValueChange = { if (!state.submitted) onVoiceIdChange(it) },
                    enabled = !state.submitted,
                    singleLine = true,
                    isError = showVoiceIdError,
                    label = {
                        Text(stringResource(
                            if (isQwen) R.string.chat_a2ui_qwen_voice_clone_prefix else R.string.chat_a2ui_voice_clone_voice_id_label,
                        ))
                    },
                    placeholder = {
                        Text(stringResource(
                            if (isQwen) R.string.chat_a2ui_qwen_voice_clone_prefix_example else R.string.chat_a2ui_voice_clone_voice_id_placeholder,
                        ))
                    },
                    trailingIcon = {
                        if (!state.submitted) {
                            TextButton(
                                onClick = {
                                    onVoiceIdChange(if (isQwen) randomVoiceSuffix() else generateRandomMinimaxVoiceId())
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = stringResource(R.string.chat_a2ui_voice_clone_generate_id),
                                    modifier = Modifier.padding(start = 4.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    },
                    supportingText = {
                        Text(
                            text = stringResource(when {
                                isQwen -> R.string.chat_a2ui_qwen_voice_clone_prefix_hint
                                showVoiceIdError -> R.string.chat_a2ui_voice_clone_voice_id_invalid
                                else -> R.string.chat_a2ui_voice_clone_voice_id_hint
                            }),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 3. 可选试听文案与模型
            if (canPreview) {
                OutlinedTextField(
                    value = state.previewText,
                    onValueChange = { if (!state.submitted) onPreviewTextChange(it) },
                    enabled = !state.submitted,
                    minLines = 2,
                    maxLines = 4,
                    isError = previewTooLong,
                    label = { Text(stringResource(R.string.chat_a2ui_voice_clone_preview_text_label)) },
                    placeholder = { Text(stringResource(R.string.chat_a2ui_voice_clone_preview_text_placeholder)) },
                    supportingText = {
                        Text(
                            text = if (previewTooLong) {
                                stringResource(R.string.chat_a2ui_voice_clone_preview_text_too_long)
                            } else {
                                stringResource(
                                    if (isQwen) R.string.chat_a2ui_qwen_voice_clone_preview_hint else R.string.chat_a2ui_voice_clone_preview_text_hint,
                                )
                            },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isQwen || state.previewText.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(
                            if (isQwen) R.string.chat_a2ui_qwen_voice_clone_target_model else R.string.chat_a2ui_voice_clone_preview_model_label,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val models = if (isQwen) QwenVoiceCloning.targetModels else PREVIEW_MODELS
                        models.forEach { modelId ->
                            OptionChip(
                                label = if (isQwen) modelId.removePrefix("qwen-audio-") else modelId,
                                selected = state.previewModel == modelId,
                                enabled = !state.submitted,
                                onClick = { onPreviewModelChange(modelId) },
                            )
                        }
                    }
                }
            }

            if (!isQwen) {
                // 4. 可折叠高级选项
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.6f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { advancedExpanded = !advancedExpanded }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.chat_a2ui_voice_clone_advanced_options),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                    )
                    Icon(
                        imageVector = if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                    )
                }

            }
            AnimatedVisibility(visible = !isQwen && advancedExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AudioPickerField(
                        label = stringResource(R.string.chat_a2ui_voice_clone_prompt_audio_label),
                        hint = stringResource(R.string.chat_a2ui_voice_clone_prompt_audio_hint),
                        path = state.promptAudioPath,
                        name = state.promptAudioName,
                        durationSeconds = state.promptAudioDurationSeconds,
                        sizeBytes = state.promptAudioSizeBytes,
                        isImporting = importingTarget == TARGET_PROMPT,
                        isPlaying = playingTarget == TARGET_PROMPT,
                        enabled = !state.submitted && importingTarget == null,
                        errorText = promptAudioError,
                        onPick = { promptPicker.launch(AUDIO_PICKER_MIME_TYPES) },
                        onTogglePlay = { togglePlayback(TARGET_PROMPT, state.promptAudioPath) },
                        onClear = {
                            if (playingTarget == TARGET_PROMPT) stopPlayback()
                            promptAudioError = null
                            onPromptAudioChange("", "", 0.0, 0L)
                        },
                    )

                    OutlinedTextField(
                        value = state.promptText,
                        onValueChange = { if (!state.submitted) onPromptTextChange(it) },
                        enabled = !state.submitted,
                        minLines = 2,
                        maxLines = 3,
                        isError = !promptPairValid,
                        label = { Text(stringResource(R.string.chat_a2ui_voice_clone_prompt_text_label)) },
                        placeholder = { Text(stringResource(R.string.chat_a2ui_voice_clone_prompt_text_placeholder)) },
                        supportingText = if (!promptPairValid) {
                            { Text(stringResource(R.string.chat_a2ui_voice_clone_prompt_pair_error)) }
                        } else null,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    VoiceCloneToggleRow(
                        label = stringResource(R.string.chat_a2ui_voice_clone_noise_reduction),
                        checked = state.noiseReduction,
                        enabled = !state.submitted,
                        onCheckedChange = onNoiseReductionChange,
                    )

                    VoiceCloneToggleRow(
                        label = stringResource(R.string.chat_a2ui_voice_clone_volume_normalization),
                        checked = state.volumeNormalization,
                        enabled = !state.submitted,
                        onCheckedChange = onVolumeNormalizationChange,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.chat_a2ui_voice_clone_language_boost),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LANGUAGE_BOOST_OPTIONS.forEach { (value, labelRes) ->
                                OptionChip(
                                    label = stringResource(labelRes),
                                    selected = state.languageBoost == value,
                                    enabled = !state.submitted,
                                    onClick = { onLanguageBoostChange(value) },
                                )
                            }
                        }
                    }
                }
            }

            // 5. 底部主提交按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        stopPlayback()
                        onSubmit(state)
                    },
                    enabled = canSubmit,
                ) {
                    if (state.submitted) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(18.dp),
                        )
                    }
                    Text(
                        text = stringResource(
                            if (state.submitted) {
                                R.string.chat_a2ui_voice_clone_submitted_button
                            } else {
                                R.string.chat_a2ui_voice_clone_submit_button
                            },
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioPickerField(
    label: String,
    hint: String,
    path: String,
    name: String,
    durationSeconds: Double,
    sizeBytes: Long,
    isImporting: Boolean,
    isPlaying: Boolean,
    enabled: Boolean,
    errorText: String?,
    onPick: () -> Unit,
    onTogglePlay: () -> Unit,
    onClear: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface,
        )
        if (path.isBlank()) {
            OutlinedButton(
                onClick = onPick,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            ) {
                if (isImporting) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.UploadFile,
                        contentDescription = null,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .size(18.dp),
                    )
                }
                Text(
                    text = stringResource(
                        if (isImporting) {
                            R.string.chat_a2ui_voice_clone_importing_audio
                        } else {
                            R.string.chat_a2ui_voice_clone_pick_audio
                        },
                    ),
                )
            }
        } else {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = colors.surfaceContainerHigh,
                contentColor = colors.onSurface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AudioFile,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = name.ifBlank { File(path).name },
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = formatAudioMeta(durationSeconds, sizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onTogglePlay,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(
                                if (isPlaying) {
                                    R.string.chat_a2ui_voice_clone_pause_audio
                                } else {
                                    R.string.chat_a2ui_voice_clone_play_audio
                                },
                            ),
                        )
                    }
                    if (enabled) {
                        IconButton(
                            onClick = onClear,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.chat_a2ui_voice_clone_clear_audio),
                            )
                        }
                    }
                }
            }
        }
        if (errorText != null) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
            )
        } else {
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun VoiceCloneToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(enabled = enabled, role = Role.Switch) { onCheckedChange(!checked) },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        GimiSwitch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val bg = if (selected) colors.secondaryContainer else Color.Transparent
    val fg = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
    Row(
        modifier = Modifier
            .heightIn(min = 32.dp)
            .clip(shape)
            .background(bg, shape)
            .then(
                if (!selected) Modifier.border(1.dp, colors.outline, shape) else Modifier,
            )
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
        )
    }
}

private suspend fun importAndValidateWorkspaceAudio(
    context: Context,
    uri: Uri,
    isPrompt: Boolean,
    isQwen: Boolean = false,
    formatErr: String,
    sizeErr: String,
    durationErr: String,
    readErr: String,
): Result<ImportedWorkspaceAudio> = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        val displayName = resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            cursor.takeIf { it.moveToFirst() }?.getString(0)
        }?.takeIf(String::isNotBlank) ?: "voice_sample"

        val ext = resolveAudioExtension(displayName, resolver.getType(uri))
        if (ext !in SUPPORTED_AUDIO_EXTENSIONS) {
            throw IllegalArgumentException(formatErr)
        }

        val workspaceRoot = AndroidAppDirectoryResolver(context.applicationContext)
            .resolve(workspaceDirectorySpec, create = true)
        val safeBase = displayName.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "voice" }
        val target = File(workspaceRoot, "$safeBase-${UUID.randomUUID().toString().take(8)}.$ext")
        try {
            val input = resolver.openInputStream(uri)
                ?: throw IllegalArgumentException(readErr)
            input.use { source ->
                target.outputStream().use(source::copyTo)
            }
            val sizeBytes = target.length()
            val durationMs = probeAudioDurationMs(target)
            val validation = if (isPrompt) {
                validatePromptAudio(ext, sizeBytes, durationMs)
            } else if (isQwen) {
                validateAudioBounds(
                    ext, sizeBytes, durationMs,
                    QwenVoiceCloning.MIN_AUDIO_DURATION_MS, QwenVoiceCloning.MAX_AUDIO_DURATION_MS,
                    maxSizeBytes = QwenVoiceCloning.MAX_AUDIO_BYTES,
                )
            } else {
                validateMainAudio(ext, sizeBytes, durationMs)
            }
            if (!validation.isValid) {
                target.delete()
                val msg = when (validation.errorReason) {
                    AudioValidationError.FORMAT -> formatErr
                    AudioValidationError.SIZE -> sizeErr
                    AudioValidationError.DURATION -> durationErr
                    null -> readErr
                }
                throw IllegalArgumentException(msg)
            }
            ImportedWorkspaceAudio(
                path = target.absolutePath,
                displayName = displayName,
                durationSeconds = (durationMs / 100.0).roundToInt() / 10.0,
                sizeBytes = sizeBytes,
            )
        } catch (t: Throwable) {
            target.delete()
            throw t
        }
    }
}

private fun probeAudioDurationMs(file: File): Long {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(file.absolutePath)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (_: Exception) {
        0L
    } finally {
        runCatching { retriever.release() }
    }
}

internal fun resolveAudioExtension(displayName: String, mimeType: String?): String {
    val fromName = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    if (fromName in SUPPORTED_AUDIO_EXTENSIONS) return fromName
    val normalizedMime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
    return when (normalizedMime) {
        "audio/mpeg", "audio/mp3" -> "mp3"
        "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a"
        "audio/wav", "audio/x-wav", "audio/vnd.wave" -> "wav"
        else -> MimeTypeMap.getSingleton().getExtensionFromMimeType(normalizedMime.orEmpty())
            ?.lowercase(Locale.ROOT)
            ?: fromName
    }
}

/** 校验 MiniMax `voice_id`：8~256 位，英文字母开头，允许字母/数字/`-`/`_`，末位不为 `-`/`_`。 */
internal fun isValidMinimaxVoiceId(value: String): Boolean =
    VOICE_ID_REGEX.matches(value.trim())

/** 生成符合 MiniMax 规则的随机 `voice_id`。 */
internal fun generateRandomMinimaxVoiceId(): String = "voice_${randomVoiceSuffix()}"

private fun randomVoiceSuffix(): String = UUID.randomUUID().toString().take(8)

/** 校验待复刻主音频：mp3/m4a/wav，1B..20MB，10s..300s。 */
internal fun validateMainAudio(
    extension: String,
    sizeBytes: Long,
    durationMs: Long,
): VoiceCloneAudioValidation = validateAudioBounds(
    extension = extension,
    sizeBytes = sizeBytes,
    durationMs = durationMs,
    minDurationMs = MAIN_MIN_DURATION_MS,
    maxDurationMs = MAIN_MAX_DURATION_MS,
)

/** 校验可选示例音频：mp3/m4a/wav，1B..20MB，严格小于 8s（1ms..7999ms）。 */
internal fun validatePromptAudio(
    extension: String,
    sizeBytes: Long,
    durationMs: Long,
): VoiceCloneAudioValidation = validateAudioBounds(
    extension = extension,
    sizeBytes = sizeBytes,
    durationMs = durationMs,
    minDurationMs = 1L,
    maxDurationMs = PROMPT_MAX_DURATION_EXCLUSIVE_MS - 1L,
)

private fun validateAudioBounds(
    extension: String,
    sizeBytes: Long,
    durationMs: Long,
    minDurationMs: Long,
    maxDurationMs: Long,
    maxSizeBytes: Long = MAX_AUDIO_BYTES,
): VoiceCloneAudioValidation {
    if (extension.lowercase(Locale.ROOT) !in SUPPORTED_AUDIO_EXTENSIONS) {
        return VoiceCloneAudioValidation(false, AudioValidationError.FORMAT)
    }
    if (sizeBytes !in 1L..maxSizeBytes) {
        return VoiceCloneAudioValidation(false, AudioValidationError.SIZE)
    }
    if (durationMs !in minDurationMs..maxDurationMs) {
        return VoiceCloneAudioValidation(false, AudioValidationError.DURATION)
    }
    return VoiceCloneAudioValidation(true)
}

/** 示例音频和对应文本必须成对出现或同时留空。 */
internal fun validateClonePromptPair(promptAudioPath: String, promptText: String): Boolean =
    (promptAudioPath.isBlank() && promptText.isBlank()) ||
        (promptAudioPath.isNotBlank() && promptText.isNotBlank())

private fun formatAudioMeta(durationSeconds: Double, sizeBytes: Long): String {
    val durText = if (durationSeconds > 0.0) {
        String.format(Locale.US, "%.1fs", durationSeconds)
    } else {
        "--"
    }
    val sizeText = when {
        sizeBytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", sizeBytes / (1024.0 * 1024.0))
        sizeBytes >= 1024L -> "${(sizeBytes / 1024L)} KB"
        sizeBytes > 0L -> "$sizeBytes B"
        else -> "--"
    }
    return "$durText · $sizeText"
}

private const val TARGET_MAIN = "main"
private const val TARGET_PROMPT = "prompt"
private const val SUBMIT_EVENT_NAME = "submit_voice_clone"
internal const val DEFAULT_VOICE_CLONE_PREVIEW_MODEL = "speech-2.8-hd"
private const val MAX_AUDIO_BYTES = 20L * 1024L * 1024L
private const val MAIN_MIN_DURATION_MS = 10_000L
private const val MAIN_MAX_DURATION_MS = 300_000L
private const val PROMPT_MAX_DURATION_EXCLUSIVE_MS = 8_000L
private const val MAX_PREVIEW_TEXT_LENGTH = 1000
private val VOICE_ID_REGEX = Regex("^[A-Za-z][A-Za-z0-9_-]{6,254}[A-Za-z0-9]$")
private val SUPPORTED_AUDIO_EXTENSIONS = setOf("mp3", "m4a", "wav")
private val AUDIO_PICKER_MIME_TYPES = arrayOf("audio/*")
private val PREVIEW_MODELS = listOf(
    "speech-2.8-hd",
    "speech-2.8-turbo",
    "speech-2.6-hd",
    "speech-2.6-turbo",
)
private val LANGUAGE_BOOST_OPTIONS = listOf(
    "" to R.string.chat_a2ui_voice_clone_lang_none,
    "auto" to R.string.chat_a2ui_voice_clone_lang_auto,
    "Chinese" to R.string.chat_a2ui_voice_clone_lang_zh,
    "Chinese,Yue" to R.string.chat_a2ui_voice_clone_lang_yue,
    "English" to R.string.chat_a2ui_voice_clone_lang_en,
    "Japanese" to R.string.chat_a2ui_voice_clone_lang_ja,
    "Korean" to R.string.chat_a2ui_voice_clone_lang_ko,
)

@Preview(name = "音色复刻卡片 · 折叠态 · 浅色", showBackground = true, widthDp = 390, locale = "zh")
@Preview(name = "音色复刻卡片 · 折叠态 · 深色", showBackground = true, widthDp = 390, locale = "zh", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun VoiceCloneCardCollapsedPreview() {
    GimiTheme {
        VoiceCloneCard(
            state = VoiceCloneFormState(
                voiceId = "voice_host_01",
                audioPath = "/workspace/sample.mp3",
                audioName = "我的录音样本.mp3",
                audioDurationSeconds = 24.5,
                audioSizeBytes = 1_850_000L,
                previewText = "你好，这是复刻音色的试听效果。",
            ),
        )
    }
}

@Preview(name = "音色复刻卡片 · 高级展开与校验报错 · 浅色", showBackground = true, widthDp = 390, locale = "zh")
@Preview(name = "音色复刻卡片 · 高级展开与校验报错 · 深色", showBackground = true, widthDp = 390, locale = "zh", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun VoiceCloneCardExpandedErrorPreview() {
    GimiTheme {
        VoiceCloneCard(
            state = VoiceCloneFormState(
                voiceId = "123bad",
                promptAudioPath = "/workspace/prompt.wav",
                promptAudioName = "短示例.wav",
                promptAudioDurationSeconds = 4.2,
                promptAudioSizeBytes = 420_000L,
                noiseReduction = true,
                languageBoost = "Chinese",
            ),
            initialAdvancedExpanded = true,
            initialMainAudioError = "主音频时长需在 10 秒至 5 分钟之间",
        )
    }
}

@Preview(name = "音色复刻卡片 · 已提交态", showBackground = true, widthDp = 390, locale = "zh")
@Composable
private fun VoiceCloneCardSubmittedPreview() {
    GimiTheme {
        VoiceCloneCard(
            state = VoiceCloneFormState(
                voiceId = "voice_studio_99",
                audioPath = "/workspace/studio.wav",
                audioName = "studio.wav",
                audioDurationSeconds = 18.0,
                audioSizeBytes = 2_400_000L,
                submitted = true,
            ),
        )
    }
}

@Preview
@Composable
private fun QwenVoiceCloneCardPreview() {
    GimiTheme {
        VoiceCloneCard(
            state = VoiceCloneFormState(voiceId = "host1", previewModel = QwenVoiceCloning.DEFAULT_MODEL),
            isQwen = true,
        )
    }
}
