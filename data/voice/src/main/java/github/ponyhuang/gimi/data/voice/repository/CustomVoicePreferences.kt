package github.ponyhuang.gimi.data.voice.repository

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import github.ponyhuang.gimi.domain.voice.model.CustomVoice
import github.ponyhuang.gimi.domain.voice.model.CustomVoiceScope
import github.ponyhuang.gimi.domain.voice.repository.CustomVoiceRepository
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 自定义音色的持久化实现：按「厂商 + 具体模型」存储用户新建的音色。
 *
 * 新增不做去重校验，每条记录分配独立 [CustomVoice.uid]；先同步落盘再更新内存状态，
 * 读取容忍损坏 JSON 或缺失字段，单条损坏仅跳过自身而不阻塞语音功能。
 */
@Singleton
class CustomVoicePreferences @Inject constructor(
    @ApplicationContext context: Context,
) : CustomVoiceRepository {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val writeMutex = Mutex()

    private val mutableVoices = MutableStateFlow(readAll())
    override val customVoices: StateFlow<List<CustomVoice>> = mutableVoices.asStateFlow()

    override fun observe(scope: CustomVoiceScope): Flow<List<CustomVoice>> =
        mutableVoices.map { list -> list.filter { it.scope == scope } }.distinctUntilChanged()

    override suspend fun add(
        scope: CustomVoiceScope,
        voiceId: String,
        displayName: String,
    ): CustomVoice = writeMutex.withLock {
        val entry = CustomVoice(
            uid = UUID.randomUUID().toString(),
            scope = scope,
            voiceId = voiceId,
            displayName = displayName,
        )
        val next = listOf(entry) + mutableVoices.value
        persist(next)
        mutableVoices.value = next
        entry
    }

    override suspend fun delete(uid: String) = writeMutex.withLock {
        val next = mutableVoices.value.filterNot { it.uid == uid }
        if (next.size == mutableVoices.value.size) return@withLock
        persist(next)
        mutableVoices.value = next
    }

    private suspend fun persist(entries: List<CustomVoice>) {
        val stored = entries.map { entry ->
            StoredCustomVoice(
                uid = entry.uid,
                vendor = entry.scope.vendor,
                modelId = entry.scope.modelId,
                voiceId = entry.voiceId,
                displayName = entry.displayName,
            )
        }
        val persisted = withContext(Dispatchers.IO) {
            preferences.edit().putString(VOICES_KEY, gson.toJson(stored)).commit()
        }
        if (!persisted) throw IOException("Failed to persist custom voices")
    }

    private fun readAll(): List<CustomVoice> {
        val raw = preferences.getString(VOICES_KEY, null) ?: return emptyList()
        val type = object : TypeToken<List<StoredCustomVoice?>>() {}.type
        return runCatching {
            val parsed: List<StoredCustomVoice?>? = gson.fromJson(raw, type)
            parsed.orEmpty().mapNotNull { item -> item?.toDomain() }
        }.getOrDefault(emptyList())
    }

    /**
     * 持久化 DTO：全可空字段容忍 Gson 对缺失字段注入的静默 null，避免构造领域对象时抛出 NPE。
     */
    private data class StoredCustomVoice(
        val uid: String? = null,
        val vendor: String? = null,
        val modelId: String? = null,
        val voiceId: String? = null,
        val displayName: String? = null,
    ) {
        fun toDomain(): CustomVoice? {
            val resolvedVendor = vendor?.takeIf(String::isNotBlank) ?: return null
            val resolvedModelId = modelId?.takeIf(String::isNotBlank) ?: return null
            val resolvedVoiceId = voiceId?.takeIf(String::isNotBlank) ?: return null
            val resolvedUid = uid?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString()
            return CustomVoice(
                uid = resolvedUid,
                scope = CustomVoiceScope(vendor = resolvedVendor, modelId = resolvedModelId),
                voiceId = resolvedVoiceId,
                displayName = displayName.orEmpty(),
            )
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "custom_voices_preferences"
        const val VOICES_KEY = "custom_voices"
    }
}
