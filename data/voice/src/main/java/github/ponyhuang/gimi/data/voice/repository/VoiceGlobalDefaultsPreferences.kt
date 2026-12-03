package github.ponyhuang.gimi.data.voice.repository

import android.content.Context
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.voice.repository.VoiceGlobalDefaults
import github.ponyhuang.gimi.domain.voice.repository.VoiceGlobalDefaultsRepository
import github.ponyhuang.gimi.domain.voice.repository.VoiceGlobalPreference
import github.ponyhuang.gimi.domain.voice.repository.VoicePipeline
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 语音界面全局配置的独立持久化。
 *
 * 链路与各链路模型（级联识别、级联合成、半级联、原生实时）全部由语音界面独立维护，
 * 与聊天界面的默认模型设置（识别 STT / 合成 TTS）完全隔离。
 * 读取容忍损坏数据：枚举名或模型 JSON 无法解析时回落默认值，不阻塞语音功能。
 */
@Singleton
class VoiceGlobalDefaultsPreferences @Inject constructor(
    @ApplicationContext context: Context,
) : VoiceGlobalDefaultsRepository {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val writeMutex = Mutex()

    private val mutableDefaults = MutableStateFlow(readPreferences())

    override val defaults: StateFlow<VoiceGlobalDefaults> = mutableDefaults.asStateFlow()

    override suspend fun update(transform: (VoiceGlobalPreference) -> VoiceGlobalPreference) = writeMutex.withLock {
        val current = mutableDefaults.value
        val updated = transform(
            VoiceGlobalPreference(
                pipeline = current.pipeline,
                cascadedRecognitionModel = current.cascadedRecognitionModel,
                cascadedSynthesisModel = current.cascadedSynthesisModel,
                semiCascadedUnderstandingModel = current.semiCascadedUnderstandingModel,
                semiCascadedSynthesisModel = current.semiCascadedSynthesisModel,
                realtimeModel = current.realtimeModel,
            ),
        )
        val next = VoiceGlobalDefaults(
            pipeline = updated.pipeline,
            cascadedRecognitionModel = updated.cascadedRecognitionModel,
            cascadedSynthesisModel = updated.cascadedSynthesisModel,
            semiCascadedUnderstandingModel = updated.semiCascadedUnderstandingModel,
            semiCascadedSynthesisModel = updated.semiCascadedSynthesisModel,
            realtimeModel = updated.realtimeModel,
        )
        if (current == next) return@withLock
        // 同步落盘后再更新内存：写入失败上抛，不会让界面误以为已保存。
        // commit 是磁盘 IO，切到 IO 调度器执行，避免调用方（通常是 Main）被阻塞。
        withContext(Dispatchers.IO) {
            val editor = preferences.edit()
            editor.putString(PIPELINE_KEY, next.pipeline.name)
            editor.putString(CASCADED_RECOGNITION_KEY, next.cascadedRecognitionModel.toJson())
            editor.putString(CASCADED_SYNTHESIS_KEY, next.cascadedSynthesisModel.toJson())
            editor.putString(SEMI_UNDERSTANDING_KEY, next.semiCascadedUnderstandingModel.toJson())
            editor.putString(SEMI_SYNTHESIS_KEY, next.semiCascadedSynthesisModel.toJson())
            editor.putString(REALTIME_MODEL_KEY, next.realtimeModel.toJson())
            if (!editor.commit()) throw IOException("Failed to persist voice global defaults")
        }
        mutableDefaults.value = next
    }

    private fun readPreferences(): VoiceGlobalDefaults = VoiceGlobalDefaults(
        pipeline = preferences.getString(PIPELINE_KEY, null)
            ?.let { raw -> runCatching { VoicePipeline.valueOf(raw) }.getOrNull() }
            ?: VoicePipeline.CASCADED,
        cascadedRecognitionModel = preferences.getString(CASCADED_RECOGNITION_KEY, null).toSelection(),
        cascadedSynthesisModel = preferences.getString(CASCADED_SYNTHESIS_KEY, null).toSelection(),
        semiCascadedUnderstandingModel = preferences.getString(SEMI_UNDERSTANDING_KEY, null).toSelection(),
        semiCascadedSynthesisModel = preferences.getString(SEMI_SYNTHESIS_KEY, null).toSelection(),
        realtimeModel = preferences.getString(REALTIME_MODEL_KEY, null).toSelection(),
    )

    private fun ModelSelection?.toJson(): String? = this?.let { gson.toJson(it) }

    private fun String?.toSelection(): ModelSelection? = this?.let { raw ->
        // Gson 对缺失字段会留 null；字段校验放在 runCatching 内，损坏记录回落默认。
        runCatching {
            gson.fromJson(raw, ModelSelection::class.java)?.takeIf { it.modelId.isNotBlank() }
        }.getOrNull()
    }

    private companion object {
        const val PREFERENCES_NAME = "voice_global_preferences"
        const val PIPELINE_KEY = "pipeline"
        const val CASCADED_RECOGNITION_KEY = "cascaded_recognition_model"
        const val CASCADED_SYNTHESIS_KEY = "cascaded_synthesis_model"
        const val SEMI_UNDERSTANDING_KEY = "semi_cascaded_understanding_model"
        const val SEMI_SYNTHESIS_KEY = "semi_cascaded_synthesis_model"
        const val REALTIME_MODEL_KEY = "realtime_model"
    }
}
