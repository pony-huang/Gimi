package github.ponyhuang.gimi.data.modelaccess.minimax.tool

import github.ponyhuang.gimi.data.modelaccess.file.FileClientSupport
import github.ponyhuang.gimi.data.modelaccess.file.awaitCancellable
import github.ponyhuang.gimi.data.modelaccess.minimax.speech.MiniMaxEndpoints
import github.ponyhuang.gimi.data.modelaccess.minimax.speech.MinimaxPendingVoiceStore
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * MiniMax 快速音色复刻请求参数。
 *
 * @property audioPath 共享工作区内待复刻音频文件路径（mp3/m4a/wav，10 秒至 5 分钟，不超过 20MB）。
 * @property voiceId 目标自定义音色 ID（8~256 位，英文字母开头，仅含字母/数字/`-`/`_`，末位不为 `-`/`_`）。
 * @property previewText 可选试听文本（不超过 1000 字符，按 T2A 字符计费，不触发 9.9 元复刻费）。
 * @property previewModel 试听语音模型，默认 `speech-2.8-hd`。
 * @property promptAudioPath 可选示例音频在工作区内的路径（小于 8 秒，需与 [promptText] 成对提供）。
 * @property promptText 可选示例音频对应的精确文本（含句末标点）。
 * @property needNoiseReduction 是否开启降噪。
 * @property needVolumeNormalization 是否开启音量归一化。
 * @property languageBoost 可选语种/方言增强（如 `auto`、`Chinese`、`English`）。
 */
data class VoiceCloneRequest(
    val audioPath: String,
    val voiceId: String,
    val previewText: String? = null,
    val previewModel: String? = null,
    val promptAudioPath: String? = null,
    val promptText: String? = null,
    val needNoiseReduction: Boolean? = null,
    val needVolumeNormalization: Boolean? = null,
    val languageBoost: String? = null,
)

/**
 * MiniMax 快速音色复刻结果。
 *
 * @property voiceId 成功创建的音色 ID。
 * @property status 音色当前激活状态（新复刻为 `pending_activation`）。
 * @property demoAudioUrl 若请求携带试听文案，则返回的试听音频下载链接。
 * @property activationNote 计费与激活窗口说明。
 */
data class VoiceCloneResult(
    val voiceId: String,
    val status: String,
    val demoAudioUrl: String? = null,
    val activationNote: String,
)

/**
 * MiniMax 可用音色列表条目（含远端已激活音色与本地 7 天待激活克隆音色）。
 *
 * @property voiceId 音色唯一标识符。
 * @property category 音色分类（`system` / `voice_cloning` / `voice_generation`）。
 * @property status 状态标记（`active` 或 `pending_activation`）。
 * @property name 展示名称（系统音色返回 `voice_name`，其它为空或取描述）。
 * @property description 音色描述或状态说明。
 * @property createdTime 远端返回的创建日期（`yyyy-mm-dd`）。
 */
data class ListedVoice(
    val voiceId: String,
    val category: String,
    val status: String,
    val name: String? = null,
    val description: String? = null,
    val createdTime: String? = null,
)

/**
 * MiniMax 音色列表查询结果。
 *
 * @property voices 合并去重后的音色条目集合。
 */
data class VoiceListResult(
    val voices: List<ListedVoice>,
)

/**
 * MiniMax 音色快速复刻与查询的官方接口客户端。
 *
 * - 内部原子串联 `/v1/files/upload`（`voice_clone` / `prompt_audio`）与 `/v1/voice_clone`；
 * - 读取本地音频严格限定在共享工作区目录 [workspaceRoot] 内，防止路径越界；
 * - 复刻成功后仅写入本地 7 天待激活记录 [pendingVoiceStore]，绝不自动调用正式 T2A 触发扣费。
 */
class MinimaxVoiceCloningApi(
    private val apiKey: String,
    private val httpClient: OkHttpClient,
    private val v1BaseUrl: String,
    private val workspaceRoot: File?,
    private val pendingVoiceStore: MinimaxPendingVoiceStore? = null,
) {
    private val effectiveApiKey = apiKey.substringBefore(',').trim()

    suspend fun cloneVoice(request: VoiceCloneRequest): VoiceCloneResult {
        val trimmedVoiceId = request.voiceId.trim()
        require(VOICE_ID_REGEX.matches(trimmedVoiceId)) {
            "voice_id 必须为 8~256 位，以英文字母开头，仅允许字母、数字、'-' 或 '_'，且末位不能为 '-' 或 '_'"
        }
        val promptPath = request.promptAudioPath?.trim().orEmpty()
        val promptText = request.promptText?.trim().orEmpty()
        require((promptPath.isEmpty() && promptText.isEmpty()) || (promptPath.isNotEmpty() && promptText.isNotEmpty())) {
            "示例音频（prompt_audio_path）与对应文本（prompt_text）必须同时提供或同时留空"
        }
        val previewText = request.previewText?.trim().takeIf { !it.isNullOrEmpty() }
        if (previewText != null) {
            require(previewText.length <= MAX_PREVIEW_TEXT_LENGTH) {
                "试听文本不能超过 $MAX_PREVIEW_TEXT_LENGTH 个字符"
            }
        }
        val previewModel = request.previewModel?.trim().takeIf { !it.isNullOrEmpty() } ?: DEFAULT_PREVIEW_MODEL
        if (previewText != null) {
            require(previewModel in SUPPORTED_PREVIEW_MODELS) {
                "不支持的试听模型: $previewModel"
            }
        }

        val (mainFile, mainMime) = resolveWorkspaceAudio(request.audioPath)
        val promptResolved = if (promptPath.isNotEmpty()) resolveWorkspaceAudio(promptPath) else null

        val mainFileId = uploadAudio(mainFile, mainMime, PURPOSE_VOICE_CLONE)
        val promptFileId = promptResolved?.let { (file, mime) ->
            uploadAudio(file, mime, PURPOSE_PROMPT_AUDIO)
        }

        val payload = buildJsonObject {
            put("file_id", mainFileId)
            put("voice_id", trimmedVoiceId)
            if (promptFileId != null && promptText.isNotEmpty()) {
                put("clone_prompt", buildJsonObject {
                    put("prompt_audio", promptFileId)
                    put("prompt_text", promptText)
                })
            }
            if (previewText != null) {
                put("text", previewText)
                put("model", previewModel)
            }
            request.needNoiseReduction?.let { put("need_noise_reduction", it) }
            request.needVolumeNormalization?.let { put("need_volume_normalization", it) }
            request.languageBoost?.trim()?.takeIf { it.isNotEmpty() }?.let { put("language_boost", it) }
        }

        val httpRequest = Request.Builder()
            .url(MiniMaxEndpoints.voiceClone(v1BaseUrl))
            .header("Authorization", "Bearer $effectiveApiKey")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val root = executeJson(httpRequest, "MiniMax voice clone")
        val demoAudioUrl = root["demo_audio"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

        pendingVoiceStore?.record(
            baseUrl = v1BaseUrl,
            apiKey = effectiveApiKey,
            voiceId = trimmedVoiceId,
        )

        return VoiceCloneResult(
            voiceId = trimmedVoiceId,
            status = STATUS_PENDING_ACTIVATION,
            demoAudioUrl = demoAudioUrl,
            activationNote = ACTIVATION_NOTE,
        )
    }

    suspend fun listVoices(voiceType: String = DEFAULT_LIST_VOICE_TYPE): VoiceListResult {
        val normalizedType = voiceType.trim().ifEmpty { DEFAULT_LIST_VOICE_TYPE }
        require(normalizedType in SUPPORTED_VOICE_TYPES) {
            "不支持的 voice_type: $normalizedType（可选: ${SUPPORTED_VOICE_TYPES.joinToString()}）"
        }
        val payload = buildJsonObject {
            put("voice_type", normalizedType)
        }
        val httpRequest = Request.Builder()
            .url(MiniMaxEndpoints.voice(v1BaseUrl))
            .header("Authorization", "Bearer $effectiveApiKey")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val root = executeJson(httpRequest, "MiniMax list voices")
        val systemVoices = parseVoices(root, "system_voice", isSystem = true)
        val cloningVoices = parseVoices(root, "voice_cloning", isSystem = false)
        val generationVoices = parseVoices(root, "voice_generation", isSystem = false)

        val pendingEntries = if (normalizedType == "all" || normalizedType == "voice_cloning") {
            val activatedIds = cloningVoices.mapTo(linkedSetOf()) { it.voiceId }
            pendingVoiceStore?.reconcileWithRemote(v1BaseUrl, effectiveApiKey, activatedIds).orEmpty()
        } else {
            emptyList()
        }

        val pendingVoices = pendingEntries.map { entry ->
            ListedVoice(
                voiceId = entry.voiceId,
                category = "voice_cloning",
                status = STATUS_PENDING_ACTIVATION,
                description = PENDING_DESCRIPTION,
            )
        }

        return VoiceListResult(
            voices = cloningVoices + pendingVoices + generationVoices + systemVoices,
        )
    }

    private suspend fun uploadAudio(file: File, mimeType: String, purpose: String): Long {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("purpose", purpose)
            .addFormDataPart(
                "file",
                FileClientSupport.asciiFileName(file.name),
                file.asRequestBody(mimeType.toMediaType()),
            )
            .build()
        val request = Request.Builder()
            .url(MiniMaxEndpoints.filesUpload(v1BaseUrl))
            .header("Authorization", "Bearer $effectiveApiKey")
            .post(body)
            .build()

        val root = executeJson(request, "MiniMax file upload ($purpose)")
        return root["file"]?.jsonObject?.get("file_id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
            ?: error("MiniMax file upload ($purpose) returned no file_id")
    }

    private suspend fun executeJson(request: Request, label: String): JsonObject =
        withContext(Dispatchers.IO) {
            httpClient.newCall(request).awaitCancellable { response ->
                val body = response.body?.string().orEmpty()
                check(response.isSuccessful) { "HTTP ${response.code} from $label: ${body.take(300)}" }
                check(body.isNotBlank()) { "$label returned an empty body" }
                val root = Json.parseToJsonElement(body).jsonObject
                checkBaseResp(root, label)
                root
            }
        }

    private fun checkBaseResp(root: JsonObject, label: String) {
        val baseResp = root["base_resp"]?.jsonObject ?: return
        val statusCode = baseResp["status_code"]?.jsonPrimitive?.intOrNull ?: 0
        if (statusCode != 0) {
            val statusMsg = baseResp["status_msg"]?.jsonPrimitive?.contentOrNull.orEmpty()
            error("$label failed (status_code=$statusCode): $statusMsg")
        }
    }

    private fun parseVoices(root: JsonObject, key: String, isSystem: Boolean): List<ListedVoice> {
        val array = root[key]?.jsonArray ?: return emptyList()
        return array.mapNotNull { element ->
            val obj = element.jsonObject
            val voiceId = obj["voice_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val descriptions = obj["description"]?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf(String::isNotBlank) }
                .orEmpty()
            val name = if (isSystem) obj["voice_name"]?.jsonPrimitive?.contentOrNull else descriptions.firstOrNull()
            val createdTime = obj["created_time"]?.jsonPrimitive?.contentOrNull
            ListedVoice(
                voiceId = voiceId,
                category = key,
                status = STATUS_ACTIVE,
                name = name,
                description = descriptions.joinToString(" / ").ifBlank { null },
                createdTime = createdTime,
            )
        }
    }

    private fun resolveWorkspaceAudio(rawPath: String): Pair<File, String> {
        val trimmed = rawPath.trim()
        require(trimmed.isNotEmpty()) { "音频文件路径不能为空" }
        val root = requireNotNull(workspaceRoot) { "共享工作区目录不可用" }.canonicalFile
        val input = File(trimmed)
        val candidate = (if (input.isAbsolute) input else File(root, trimmed)).canonicalFile
        require(candidate != root && candidate.toPath().startsWith(root.toPath())) {
            "音频文件必须位于应用共享工作区内: $trimmed"
        }
        require(candidate.isFile) { "在工作区内未找到音频文件: $trimmed" }
        val length = candidate.length()
        require(length in 1L..MAX_AUDIO_BYTES) {
            "音频文件大小必须在 1 字节至 20 MB 之间（当前 ${length / (1024 * 1024)} MB）"
        }
        val ext = candidate.extension.lowercase(Locale.ROOT)
        val mimeType = AUDIO_MIME_BY_EXTENSION[ext]
            ?: throw IllegalArgumentException("仅支持 mp3、m4a、wav 音频格式，当前为: .$ext")
        return candidate to mimeType
    }

    companion object {
        const val PURPOSE_VOICE_CLONE = "voice_clone"
        const val PURPOSE_PROMPT_AUDIO = "prompt_audio"
        const val DEFAULT_PREVIEW_MODEL = "speech-2.8-hd"
        const val DEFAULT_LIST_VOICE_TYPE = "voice_cloning"
        const val STATUS_PENDING_ACTIVATION = "pending_activation"
        const val STATUS_ACTIVE = "active"
        const val MAX_AUDIO_BYTES = 20L * 1024L * 1024L
        const val MAX_PREVIEW_TEXT_LENGTH = 1000
        private const val ACTIVATION_NOTE =
            "音色已创建但处于待激活状态（7 天内有效）。在首次用于正式语音合成前不会产生复刻费，暂不会出现在远端 get_voice 列表，但已同步至本机音色选择器。"
        private const val PENDING_DESCRIPTION = "克隆音色 · 待首次语音合成激活（7天有效）"

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val VOICE_ID_REGEX = Regex("^[A-Za-z][A-Za-z0-9_-]{6,254}[A-Za-z0-9]$")
        private val AUDIO_MIME_BY_EXTENSION = mapOf(
            "mp3" to "audio/mpeg",
            "m4a" to "audio/mp4",
            "wav" to "audio/wav",
        )
        val SUPPORTED_PREVIEW_MODELS = setOf(
            "speech-2.8-hd",
            "speech-2.8-turbo",
            "speech-2.6-hd",
            "speech-2.6-turbo",
            "speech-02-hd",
            "speech-02-turbo",
            "speech-01-hd",
            "speech-01-turbo",
        )
        private val SUPPORTED_VOICE_TYPES = setOf(
            "all",
            "system",
            "voice_cloning",
            "voice_generation",
        )
    }
}
