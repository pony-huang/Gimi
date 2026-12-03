package github.ponyhuang.gimi.data.agent.a2ui

import github.ponyhuang.gimi.domain.modelcatalog.model.QwenVoiceCloning
import kotlinx.serialization.json.*

/** 固定设备/表单模板及主 Agent 自由组合共用的创建输入。 */
internal object A2uiDirectComposition {
    const val DEVICE_CONTROLS = "device_controls"
    const val VOICE_CLONE = "voice_clone"
    const val QWEN_VOICE_CLONE = "qwen_voice_clone"
    val deviceTypes = setOf("Column", "MediaVolumeSlider", "FlashlightSwitch")

    fun components(template: String?, raw: Any?): JsonArray {
        if (template == null) return parse(raw, "components") as? JsonArray
            ?: throw IllegalArgumentException("components must be a JSON array of flat components")
        require(raw == null) {
            "Use template_id alone or supply components for a custom composition"
        }
        return when (template) {
            DEVICE_CONTROLS -> buildJsonArray {
                add(buildJsonObject {
                    put("id", "root")
                    put("component", "Column")
                    putJsonArray("children") { add("volume"); add("flashlight") }
                })
                add(component("volume", "MediaVolumeSlider"))
                add(component("flashlight", "FlashlightSwitch"))
            }
            VOICE_CLONE, QWEN_VOICE_CLONE -> buildJsonArray {
                add(buildJsonObject {
                    put("id", "root")
                    put("component", "VoiceCloneCard")
                    if (template == QWEN_VOICE_CLONE) put("provider", "qwen")
                    put("voiceId", pathBinding(if (template == QWEN_VOICE_CLONE) "/prefix" else "/voiceId"))
                    put("audioPath", pathBinding("/audioPath"))
                    put("audioName", pathBinding("/audioName"))
                    put("audioDurationSeconds", pathBinding("/audioDurationSeconds"))
                    put("audioSizeBytes", pathBinding("/audioSizeBytes"))
                    put("previewText", pathBinding("/previewText"))
                    put("previewModel", pathBinding(if (template == QWEN_VOICE_CLONE) "/targetModel" else "/previewModel"))
                    if (template == VOICE_CLONE) {
                        put("promptAudioPath", pathBinding("/promptAudioPath"))
                        put("promptAudioName", pathBinding("/promptAudioName"))
                        put("promptAudioDurationSeconds", pathBinding("/promptAudioDurationSeconds"))
                        put("promptAudioSizeBytes", pathBinding("/promptAudioSizeBytes"))
                        put("promptText", pathBinding("/promptText"))
                        put("noiseReduction", pathBinding("/noiseReduction"))
                        put("volumeNormalization", pathBinding("/volumeNormalization"))
                        put("languageBoost", pathBinding("/languageBoost"))
                    }
                    put("submitted", pathBinding("/submitted"))
                })
            }
            else -> throw IllegalArgumentException("Unknown template_id: $template")
        }
    }

    fun data(raw: Any?): JsonObject = if (raw == null) JsonObject(emptyMap()) else {
        parse(raw, "data") as? JsonObject ?: throw IllegalArgumentException("data must be a JSON object")
    }

    fun data(template: String?, raw: Any?): JsonObject = when (template) {
        null -> data(raw)
        DEVICE_CONTROLS -> {
            require(raw == null) { "Fixed templates do not accept initial data" }
            JsonObject(emptyMap())
        }
        VOICE_CLONE, QWEN_VOICE_CLONE -> {
            val prefill = if (raw == null) JsonObject(emptyMap()) else data(raw)
            buildJsonObject {
                put("audioPath", "")
                put("audioName", "")
                put("audioDurationSeconds", 0)
                put("audioSizeBytes", 0)
                put("previewText", (prefill["previewText"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                put("submitted", false)
                if (template == QWEN_VOICE_CLONE) {
                    val model = (prefill["targetModel"] as? JsonPrimitive)?.contentOrNull
                    require(model == null || model in QwenVoiceCloning.targetModels) {
                        "Unsupported Qwen targetModel: $model"
                    }
                    put("targetModel", model ?: QwenVoiceCloning.DEFAULT_MODEL)
                    put("prefix", (prefill["prefix"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                } else {
                    put("voiceId", (prefill["voiceId"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                    put(
                        "previewModel",
                        (prefill["previewModel"] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
                            ?: "speech-2.8-hd",
                    )
                    put("promptAudioPath", "")
                    put("promptAudioName", "")
                    put("promptAudioDurationSeconds", 0)
                    put("promptAudioSizeBytes", 0)
                    put("promptText", (prefill["promptText"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                    put("noiseReduction", (prefill["noiseReduction"] as? JsonPrimitive)?.booleanOrNull ?: false)
                    put("volumeNormalization", (prefill["volumeNormalization"] as? JsonPrimitive)?.booleanOrNull ?: false)
                    put("languageBoost", (prefill["languageBoost"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                }
            }
        }
        else -> throw IllegalArgumentException("Unknown template_id: $template")
    }

    fun catalogTypes(schema: String): Set<String> =
        (Json.parseToJsonElement(schema).jsonObject["components"] as? JsonObject)?.keys.orEmpty()

    private fun parse(raw: Any?, field: String): JsonElement {
        val text = raw as? String ?: throw IllegalArgumentException("$field must be a JSON string")
        require(text.length <= 256 * 1024) { "$field is too large" }
        return Json.parseToJsonElement(text)
    }

    private fun component(id: String, type: String) = buildJsonObject {
        put("id", id)
        put("component", type)
    }

    private fun pathBinding(path: String) = buildJsonObject {
        put("path", path)
    }
}
