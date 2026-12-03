package github.ponyhuang.gimi.data.modelaccess.minimax.speech

import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MinimaxPendingVoiceStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun recordsVoicesPerScopeWithoutStoringRawApiKeysAndPrunesAfterSevenDays() = runTest {
        var now = 1_700_000_000L
        val dir = tempFolder.newFolder("pending")
        val store = MinimaxPendingVoiceStore(dir, clockEpochSeconds = { now })

        store.record("https://api.minimax.cn/v1", "secret-cn-key-1", "voice_cn_01", now)
        store.record("https://api.minimax.io/v1", "secret-cn-key-1", "voice_io_01", now)
        store.record("https://api.minimax.cn/v1", "secret-cn-key-2", "voice_cn_02", now)

        val persistedJson = File(dir, "pending_voices.json").readText(Charsets.UTF_8)
        assertFalse(persistedJson.contains("secret-cn-key-1"))
        assertFalse(persistedJson.contains("secret-cn-key-2"))

        assertEquals(listOf("voice_cn_01"), store.listPending("https://api.minimax.cn/v1", "secret-cn-key-1").map { it.voiceId })
        assertEquals(listOf("voice_io_01"), store.listPending("https://api.minimax.io/v1", "secret-cn-key-1").map { it.voiceId })
        assertEquals(listOf("voice_cn_02"), store.listPending("https://api.minimax.cn/v1", "secret-cn-key-2").map { it.voiceId })

        now += MinimaxPendingVoiceStore.PENDING_TTL_SECONDS - 1L
        assertEquals(1, store.listPending("https://api.minimax.cn/v1", "secret-cn-key-1").size)

        now += 1L
        assertEquals(emptyList<MinimaxPendingVoice>(), store.listPending("https://api.minimax.cn/v1", "secret-cn-key-1"))
    }

    @Test
    fun reconcileRemovesActivatedRemoteVoicesForSameScopeOnly() = runTest {
        val now = 1_700_000_000L
        val dir = tempFolder.newFolder("reconcile")
        val store = MinimaxPendingVoiceStore(dir, clockEpochSeconds = { now })

        store.record("https://api.minimax.cn/v1", "key-a", "voice_active_now", now)
        store.record("https://api.minimax.cn/v1", "key-a", "voice_still_pending", now + 10L)
        store.record("https://api.minimax.cn/v1", "key-b", "voice_active_now", now)

        val remaining = store.reconcileWithRemote(
            baseUrl = "https://api.minimax.cn/v1",
            apiKey = "key-a",
            activatedVoiceIds = setOf("voice_active_now"),
        )
        assertEquals(listOf("voice_still_pending"), remaining.map { it.voiceId })
        assertEquals(
            listOf("voice_active_now"),
            store.listPending("https://api.minimax.cn/v1", "key-b").map { it.voiceId },
        )
    }
}
