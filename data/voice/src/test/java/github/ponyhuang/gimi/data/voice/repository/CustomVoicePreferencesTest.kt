package github.ponyhuang.gimi.data.voice.repository

import android.content.SharedPreferences
import github.ponyhuang.gimi.domain.voice.model.CustomVoiceScope
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自定义音色持久化测试：验证按「厂商 + 具体模型」作用域隔离、允许重复音色 ID、精确单条删除与损坏数据容错。
 */
class CustomVoicePreferencesTest {
    private val openaiTts = CustomVoiceScope(vendor = "openai", modelId = "gpt-4o-mini-tts")
    private val qwenTts = CustomVoiceScope(vendor = "qwen", modelId = "cosyvoice-v2")
    private val qwenRealtime = CustomVoiceScope(vendor = "qwen", modelId = "qwen-audio-3.1-realtime-plus")

    private fun memoryPreferences(): Pair<SharedPreferences, MutableMap<String, Any?>> {
        val values = mutableMapOf<String, Any?>()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { editor.putString(any(), any()) } answers { values[firstArg()] = secondArg(); editor }
        every { editor.commit() } returns true
        val preferences = mockk<SharedPreferences>()
        every { preferences.all } answers { values.toMap() }
        every { preferences.getString(any(), any()) } answers { values[firstArg()] as? String ?: secondArg() }
        every { preferences.edit() } returns editor
        return preferences to values
    }

    private fun repository(preferences: SharedPreferences) = CustomVoicePreferences(mockk {
        every { getSharedPreferences(any(), any()) } returns preferences
    })

    @Test
    fun `voices are scoped to vendor and concrete model`() = runTest {
        val repository = repository(memoryPreferences().first)
        repository.add(openaiTts, "voice-openai", "OpenAI Clone")
        repository.add(qwenTts, "voice-qwen-tts", "")
        repository.add(qwenRealtime, "voice-qwen-rt", "实时女声")

        val openaiItems = repository.observe(openaiTts).first()
        assertEquals(1, openaiItems.size)
        assertEquals("voice-openai", openaiItems.single().voiceId)
        assertEquals("OpenAI Clone", openaiItems.single().effectiveName)

        val qwenTtsItems = repository.observe(qwenTts).first()
        assertEquals(1, qwenTtsItems.size)
        assertEquals("voice-qwen-tts", qwenTtsItems.single().voiceId)
        assertEquals("voice-qwen-tts", qwenTtsItems.single().effectiveName)

        val qwenRtItems = repository.observe(qwenRealtime).first()
        assertEquals(1, qwenRtItems.size)
        assertEquals("实时女声", qwenRtItems.single().effectiveName)
    }

    @Test
    fun `duplicate voice IDs are allowed without validation and deleted individually by uid`() = runTest {
        val (preferences, _) = memoryPreferences()
        val repository = repository(preferences)

        val first = repository.add(qwenTts, "same-id", "别名一")
        val second = repository.add(qwenTts, "same-id", "别名二")
        assertNotEquals(first.uid, second.uid)

        assertEquals(2, repository.customVoices.value.size)

        repository.delete(first.uid)
        val remaining = repository(preferences).customVoices.value
        assertEquals(1, remaining.size)
        assertEquals(second.uid, remaining.single().uid)
        assertEquals("别名二", remaining.single().displayName)
    }

    @Test
    fun `corrupted json and incomplete entries are skipped gracefully`() {
        val (preferences, values) = memoryPreferences()
        values["custom_voices"] = """[null,{"vendor":"","modelId":"m","voiceId":"v"},""" +
            """{"uid":"u1","vendor":"qwen","modelId":"cosyvoice-v2","voiceId":"valid-1","displayName":null}]"""

        val loaded = repository(preferences).customVoices.value
        assertEquals(1, loaded.size)
        assertEquals("valid-1", loaded.single().voiceId)
        assertEquals("valid-1", loaded.single().effectiveName)

        values["custom_voices"] = "{broken-json"
        assertTrue(repository(preferences).customVoices.value.isEmpty())
    }

    @Test
    fun `failed commit propagates and leaves in-memory state unchanged`() = runTest {
        val (preferences, _) = memoryPreferences()
        val repository = repository(preferences)
        repository.add(openaiTts, "v1", "")

        every { preferences.edit() } returns mockk<SharedPreferences.Editor>(relaxed = true)
        try {
            repository.add(openaiTts, "v2", "")
            throw AssertionError("add should propagate failed commit")
        } catch (_: IOException) {
            // expected
        }
        assertEquals(listOf("v1"), repository.customVoices.value.map { it.voiceId })
    }
}
