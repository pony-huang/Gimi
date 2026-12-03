package github.ponyhuang.gimi.data.modelaccess.minimax.tool

import com.google.adk.kt.tools.FunctionTool
import com.google.adk.kt.tools.ToolContext
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.Schema
import com.google.adk.kt.types.Type
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolIds
import java.io.IOException
import kotlinx.coroutines.CancellationException

/**
 * 通过 MiniMax 官方接口执行音色快速复刻或查询可用音色。
 *
 * 高价值的不可逆音色删除能力明确不暴露给 Agent。
 */
class MinimaxVoiceCloningTool private constructor(
    private val api: MinimaxVoiceCloningApi,
    name: String,
    description: String,
    private val mode: Mode,
) : FunctionTool(name = name, description = description, requiresConfirmation = false) {

    private enum class Mode {
        CLONE_VOICE,
        LIST_VOICES,
    }

    override fun declaration(): FunctionDeclaration = when (mode) {
        Mode.CLONE_VOICE -> cloneDeclaration()
        Mode.LIST_VOICES -> listDeclaration()
    }

    override suspend fun execute(context: ToolContext, args: Map<String, Any?>): Any = when (mode) {
        Mode.CLONE_VOICE -> executeClone(args)
        Mode.LIST_VOICES -> executeList(args)
    }

    private suspend fun executeClone(args: Map<String, Any?>): Any {
        val audioPath = (args[ARG_AUDIO_PATH] as? String)?.takeIf(String::isNotBlank)
            ?: return mapOf(ERROR_KEY to "Missing required argument: $ARG_AUDIO_PATH")
        val voiceId = (args[ARG_VOICE_ID] as? String)?.takeIf(String::isNotBlank)
            ?: return mapOf(ERROR_KEY to "Missing required argument: $ARG_VOICE_ID")
        val request = VoiceCloneRequest(
            audioPath = audioPath,
            voiceId = voiceId,
            previewText = args[ARG_PREVIEW_TEXT] as? String,
            previewModel = args[ARG_PREVIEW_MODEL] as? String,
            promptAudioPath = args[ARG_PROMPT_AUDIO_PATH] as? String,
            promptText = args[ARG_PROMPT_TEXT] as? String,
            needNoiseReduction = args[ARG_NOISE_REDUCTION] as? Boolean,
            needVolumeNormalization = args[ARG_VOLUME_NORMALIZATION] as? Boolean,
            languageBoost = args[ARG_LANGUAGE_BOOST] as? String,
        )
        return try {
            val result = api.cloneVoice(request)
            buildMap {
                put("voice_id", result.voiceId)
                put("status", result.status)
                result.demoAudioUrl?.let { put("demo_audio_url", it) }
                put("activation_note", result.activationNote)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            mapOf(ERROR_KEY to (error.message ?: "MiniMax voice clone failed"))
        } catch (error: IllegalArgumentException) {
            mapOf(ERROR_KEY to (error.message ?: "Invalid MiniMax voice clone argument"))
        } catch (error: IllegalStateException) {
            mapOf(ERROR_KEY to (error.message ?: "MiniMax voice clone failed"))
        }
    }

    private suspend fun executeList(args: Map<String, Any?>): Any {
        val voiceType = (args[ARG_VOICE_TYPE] as? String)?.takeIf(String::isNotBlank)
            ?: MinimaxVoiceCloningApi.DEFAULT_LIST_VOICE_TYPE
        return try {
            val result = api.listVoices(voiceType)
            mapOf(
                "voices" to result.voices.map { voice ->
                    buildMap<String, Any?> {
                        put("voice_id", voice.voiceId)
                        put("category", voice.category)
                        put("status", voice.status)
                        voice.name?.let { put("name", it) }
                        voice.description?.let { put("description", it) }
                        voice.createdTime?.let { put("created_time", it) }
                    }
                },
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            mapOf(ERROR_KEY to (error.message ?: "MiniMax list voices failed"))
        } catch (error: IllegalArgumentException) {
            mapOf(ERROR_KEY to (error.message ?: "Invalid MiniMax list voices argument"))
        } catch (error: IllegalStateException) {
            mapOf(ERROR_KEY to (error.message ?: "MiniMax list voices failed"))
        }
    }

    private fun cloneDeclaration(): FunctionDeclaration = FunctionDeclaration(
        name = name,
        description = description,
        parameters = Schema(
            type = Type.OBJECT,
            properties = mapOf(
                ARG_AUDIO_PATH to Schema(
                    type = Type.STRING,
                    description = "共享工作区内的待复刻音频路径（支持 mp3/m4a/wav，时长 10 秒至 5 分钟，大小不超过 20MB）。",
                ),
                ARG_VOICE_ID to Schema(
                    type = Type.STRING,
                    description = "自定义音色 ID：8~256 位，英文字母开头，仅允许字母、数字、'-'、'_'，末位不能为 '-' 或 '_'。",
                ),
                ARG_PREVIEW_TEXT to Schema(
                    type = Type.STRING,
                    description = "可选试听文本（不超过 1000 字），填写后返回 demo_audio_url 试听音频。",
                ),
                ARG_PREVIEW_MODEL to Schema(
                    type = Type.STRING,
                    description = "试听使用的语音模型，默认 speech-2.8-hd。",
                    enum = MinimaxVoiceCloningApi.SUPPORTED_PREVIEW_MODELS.toList(),
                ),
                ARG_PROMPT_AUDIO_PATH to Schema(
                    type = Type.STRING,
                    description = "可选示例音频的工作区路径（小于 8 秒，mp3/m4a/wav，不超过 20MB）；须与 prompt_text 同时提供。",
                ),
                ARG_PROMPT_TEXT to Schema(
                    type = Type.STRING,
                    description = "可选示例音频对应的准确文本（含句末标点）；须与 prompt_audio_path 同时提供。",
                ),
                ARG_NOISE_REDUCTION to Schema(
                    type = Type.BOOLEAN,
                    description = "是否开启音频降噪，默认 false。",
                ),
                ARG_VOLUME_NORMALIZATION to Schema(
                    type = Type.BOOLEAN,
                    description = "是否开启音量归一化，默认 false。",
                ),
                ARG_LANGUAGE_BOOST to Schema(
                    type = Type.STRING,
                    description = "可选语种或方言增强，如 auto、Chinese、Chinese,Yue、English。",
                ),
            ),
            required = listOf(ARG_AUDIO_PATH, ARG_VOICE_ID),
        ),
    )

    private fun listDeclaration(): FunctionDeclaration = FunctionDeclaration(
        name = name,
        description = description,
        parameters = Schema(
            type = Type.OBJECT,
            properties = mapOf(
                ARG_VOICE_TYPE to Schema(
                    type = Type.STRING,
                    description = "要查询的音色类别，默认 voice_cloning（返回已激活与本机 7 天待激活克隆音色）。",
                    enum = listOf("voice_cloning", "voice_generation", "system", "all"),
                ),
            ),
            required = emptyList(),
        ),
    )

    companion object {
        fun cloneVoice(api: MinimaxVoiceCloningApi): MinimaxVoiceCloningTool =
            MinimaxVoiceCloningTool(
                api = api,
                name = OfficialToolIds.MINIMAX_CLONE_VOICE,
                description = "上传工作区音频样本并调用 MiniMax 音色快速复刻接口生成自定义 voice_id（可选返回试听音频）。",
                mode = Mode.CLONE_VOICE,
            )

        fun listVoices(api: MinimaxVoiceCloningApi): MinimaxVoiceCloningTool =
            MinimaxVoiceCloningTool(
                api = api,
                name = OfficialToolIds.MINIMAX_LIST_VOICES,
                description = "查询 MiniMax 当前账号的可用音色（含已激活音色与本机记录的 7 天待激活克隆音色）。",
                mode = Mode.LIST_VOICES,
            )

        private const val ARG_AUDIO_PATH = "audio_path"
        private const val ARG_VOICE_ID = "voice_id"
        private const val ARG_PREVIEW_TEXT = "preview_text"
        private const val ARG_PREVIEW_MODEL = "preview_model"
        private const val ARG_PROMPT_AUDIO_PATH = "prompt_audio_path"
        private const val ARG_PROMPT_TEXT = "prompt_text"
        private const val ARG_NOISE_REDUCTION = "need_noise_reduction"
        private const val ARG_VOLUME_NORMALIZATION = "need_volume_normalization"
        private const val ARG_LANGUAGE_BOOST = "language_boost"
        private const val ARG_VOICE_TYPE = "voice_type"
        private const val ERROR_KEY = "error"
    }
}
