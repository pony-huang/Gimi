package github.ponyhuang.gimi.data.modelaccess.qwen.tool

import com.google.adk.kt.tools.FunctionTool
import com.google.adk.kt.tools.ToolContext
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.Schema
import com.google.adk.kt.types.Type
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolIds
import github.ponyhuang.gimi.domain.modelcatalog.model.QwenVoiceCloning
import java.io.IOException
import kotlinx.coroutines.CancellationException

/** 千问 AI 平台的创建和查询工具，两个函数共用同一复刻 API。 */
internal class QwenVoiceCloningTool private constructor(
    private val api: QwenVoiceCloningApi,
    name: String,
    description: String,
    private val parameters: Schema,
) : FunctionTool(name = name, description = description, requiresConfirmation = false) {
    override fun declaration() = FunctionDeclaration(name, description, parameters = parameters)

    override suspend fun execute(context: ToolContext, args: Map<String, Any?>): Any = try {
        if (name == OfficialToolIds.QWEN_CLONE_VOICE) cloneVoice(args) else listVoices(args)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: IOException) {
        mapOf("error" to (error.message ?: "Qwen request failed"))
    } catch (error: IllegalArgumentException) {
        mapOf("error" to (error.message ?: "Invalid Qwen voice argument"))
    } catch (error: IllegalStateException) {
        mapOf("error" to (error.message ?: "Invalid Qwen response"))
    }

    private suspend fun cloneVoice(args: Map<String, Any?>): Map<String, String> {
        val audioPath = args.requiredText("audio_path")
        val prefix = args.requiredText("prefix")
        val model = args.requiredText("target_model")
        val preview = (args["preview_text"] as? String)?.trim().orEmpty()
        require(preview.length <= QwenVoiceCloning.MAX_PREVIEW_TEXT_LENGTH) { "preview_text must be at most 1000 characters" }
        require(preview.isEmpty() || model in QwenVoiceCloning.ttsModels) { "Preview requires a Qwen-Audio TTS target model" }
        val id = api.cloneVoice(audioPath, prefix, model)
        val result = mutableMapOf("voice_id" to id, "target_model" to model)
        if (preview.isNotEmpty()) {
            // 试听失败时仍需交付已创建的 ID，避免把合成失败当成创建失败而重复复刻。
            try {
                result["demo_audio_url"] = api.previewVoice(id, model, preview)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: IOException) {
                result["preview_error"] = error.message ?: "Preview failed"
            } catch (error: IllegalStateException) {
                result["preview_error"] = error.message ?: "Preview failed"
            }
        }
        return result
    }

    private suspend fun listVoices(args: Map<String, Any?>): Map<String, Any> {
        val rawPage = args["page_index"] ?: 0
        val page = (rawPage as? Number)?.toDouble()
        require(page != null && page in 0.0..1_000_000.0 && page == page.toInt().toDouble()) {
            "page_index must be a non-negative integer"
        }
        return api.listVoices(page.toInt())
    }

    private fun Map<String, Any?>.requiredText(key: String): String =
        (get(key) as? String)?.trim()?.takeIf(String::isNotEmpty)
            ?: throw IllegalArgumentException("Missing required argument: $key")

    companion object {
        fun create(api: QwenVoiceCloningApi): List<FunctionTool> = listOf(
            QwenVoiceCloningTool(
                api,
                OfficialToolIds.QWEN_CLONE_VOICE,
                "使用千问 AI 平台复刻 Qwen-Audio 音色。音色仅适用于绑定的目标模型。TTS 可选付费试听。",
                Schema(
                    type = Type.OBJECT,
                    properties = mapOf(
                        "audio_path" to Schema(type = Type.STRING, description = "共享工作区音频路径（WAV、MP3 或 M4A，不超过 10 MB、5–60 秒）"),
                        "prefix" to Schema(type = Type.STRING, description = "音色前缀，1–10 位英文字母或数字，完整 ID 由平台生成"),
                        "target_model" to Schema(type = Type.STRING, enum = QwenVoiceCloning.targetModels.toList()),
                        "preview_text" to Schema(type = Type.STRING, description = "可选试听文案，最多 1000 字，仅 Qwen-Audio TTS 支持"),
                    ),
                    required = listOf("audio_path", "prefix", "target_model"),
                ),
            ),
            QwenVoiceCloningTool(
                api,
                OfficialToolIds.QWEN_LIST_VOICES,
                "分页查询千问 AI 平台账号下的 Qwen-Audio 自定义音色及部署状态。",
                Schema(
                    type = Type.OBJECT,
                    properties = mapOf(
                        "page_index" to Schema(type = Type.INTEGER, description = "页码索引，从 0 开始，每页 20 条"),
                    ),
                ),
            ),
        )
    }
}
