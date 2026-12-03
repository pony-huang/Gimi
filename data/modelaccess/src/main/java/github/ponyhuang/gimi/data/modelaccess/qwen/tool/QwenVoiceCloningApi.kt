package github.ponyhuang.gimi.data.modelaccess.qwen.tool

import github.ponyhuang.gimi.data.modelaccess.file.awaitCancellable
import github.ponyhuang.gimi.domain.modelcatalog.model.QwenVoiceCloning
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.buffer
import okio.source

/** 千问音色复刻、查询与试听请求共用同一个平台账号。 */
internal class QwenVoiceCloningApi(
    httpClient: OkHttpClient,
    apiKey: String,
    private val workspaceRoot: File?,
) {
    private val apiKey = apiKey.substringBefore(',').trim()
    private val client = httpClient.newBuilder()
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .build()

    suspend fun cloneVoice(audioPath: String, prefix: String, model: String): String {
        require(model in QwenVoiceCloning.targetModels) { "Unsupported Qwen target_model: $model" }
        require(QwenVoiceCloning.isValidPrefix(prefix)) { "prefix must contain 1 to 10 ASCII letters or digits" }
        val audio = withContext(Dispatchers.IO) { workspaceAudioDataUri(audioPath) }
        val output = enroll("create_voice") {
            put("target_model", model)
            put("prefix", prefix)
            put("audio", audio)
        }
        return output.text("voice_id") ?: error("Qwen did not return a voice ID")
    }

    suspend fun listVoices(pageIndex: Int): Map<String, Any> {
        val output = enroll("list_voice") {
            put("page_index", pageIndex)
            put("page_size", PAGE_SIZE)
        }
        val entries = output["voice_list"] as? JsonArray ?: error("Invalid Qwen voice list")
        val voices = entries.filterIsInstance<JsonObject>().mapNotNull { entry ->
            val voiceId = entry.text("voice_id") ?: return@mapNotNull null
            val model = entry.text("target_model")?.takeIf { it in QwenVoiceCloning.targetModels }
                ?: return@mapNotNull null
            buildMap<String, String> {
                put("voice_id", voiceId)
                put("target_model", model)
                entry.text("status")?.let { put("status", it) }
                entry.text("gmt_create")?.let { put("created_time", it) }
            }
        }
        return mapOf("voices" to voices, "page_index" to pageIndex, "has_more" to (entries.size >= PAGE_SIZE))
    }

    suspend fun previewVoice(voiceId: String, model: String, text: String): String {
        // 创建返回音色 ID 时可能尚未部署，试听只在音色就绪后发起一次。
        val status = withTimeoutOrNull(15_000L) { waitForDeployment(voiceId) } ?: "DEPLOYING"
        check(status == "OK") { "Qwen voice status: $status" }
        val output = post("SpeechSynthesizer", buildJsonObject {
            put("model", model)
            putJsonObject("input") {
                put("text", text)
                put("voice", voiceId)
                put("format", "mp3")
            }
        })
        return (output["audio"] as? JsonObject)?.text("url") ?: error("Qwen did not return a preview URL")
    }

    private suspend fun waitForDeployment(voiceId: String): String {
        while (true) {
            val status = enroll("query_voice") { put("voice_id", voiceId) }.text("status")
                ?: error("Qwen did not return a voice status")
            if (status != "DEPLOYING") return status
            delay(1_000L)
        }
    }

    private suspend fun enroll(action: String, fields: JsonObjectBuilder.() -> Unit): JsonObject =
        post("customization", buildJsonObject {
            put("model", "voice-enrollment")
            putJsonObject("input") {
                put("action", action)
                fields()
            }
        })

    private suspend fun post(operation: String, body: JsonObject): JsonObject {
        val payload = body.toString().toRequestBody(JSON)
        val request = Request.Builder()
            .url("https://${QwenVoiceCloning.HOST}/api/v1/services/audio/tts/$operation")
            .header("Authorization", "Bearer $apiKey")
            .post(object : RequestBody() {
                override fun contentType() = payload.contentType()
                override fun contentLength() = payload.contentLength()
                override fun isOneShot() = true
                override fun writeTo(sink: BufferedSink) = payload.writeTo(sink)
            })
            .build()
        return client.newCall(request).awaitCancellable { response ->
            val bodyText = response.body?.string().orEmpty()
            val root = try {
                Json.parseToJsonElement(bodyText) as? JsonObject
            } catch (_: IllegalArgumentException) {
                null
            }
            val code = root?.text("code")
            if (!response.isSuccessful || code != null) {
                // 错误正文可能包含请求内容，只返回状态和服务端错误码。
                val safeCode = code?.takeIf { ERROR_CODE.matches(it) }
                throw IOException("Qwen request failed (HTTP ${response.code}${safeCode?.let { ", $it" }.orEmpty()})")
            }
            root?.get("output") as? JsonObject ?: error("Invalid Qwen response")
        }
    }

    private fun workspaceAudioDataUri(rawPath: String): String {
        val root = requireNotNull(workspaceRoot) { "Workspace is unavailable" }.canonicalFile
        val input = File(rawPath)
        val candidate = (if (input.isAbsolute) input else File(root, rawPath)).canonicalFile
        require(candidate != root && candidate.toPath().startsWith(root.toPath()) && candidate.isFile) {
            "Select an audio file from the app workspace"
        }
        val mime = when (candidate.extension.lowercase()) {
            "wav" -> "audio/wav"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            else -> throw IllegalArgumentException("Only WAV, MP3 and M4A samples are supported")
        }
        val data = candidate.source().buffer().use { source ->
            require(!source.request(QwenVoiceCloning.MAX_AUDIO_BYTES + 1)) { "Audio must be at most 10 MB" }
            source.readByteString().base64()
        }
        require(data.isNotEmpty()) { "Audio file is empty" }
        return "data:$mime;base64,$data"
    }

    private fun JsonObject.text(key: String): String? =
        (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)

    private companion object {
        const val PAGE_SIZE = 20
        val ERROR_CODE = Regex("[A-Za-z0-9._-]{1,80}")
        val JSON = "application/json".toMediaType()
    }
}
