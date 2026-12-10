package github.ponyhuang.gimi.data.modelaccess.qwen.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import github.ponyhuang.gimi.domain.voice.model.VoiceCategory

/** 千问音频 TTS 各模型的系统音色目录。 */
class QwenAudioTtsVoicesTest {

    @Test
    fun eachModelResolvesItsOwnVoiceTable() {
        assertEquals(
            QwenAudioTtsVoices.flash31,
            QwenAudioTtsVoices.forModel(QwenAudioTtsVoices.MODEL_ID_31_FLASH),
        )
        assertEquals(
            QwenAudioTtsVoices.plus31,
            QwenAudioTtsVoices.forModel(QwenAudioTtsVoices.MODEL_ID_31_PLUS),
        )
        assertEquals(
            QwenAudioTtsVoices.flash30,
            QwenAudioTtsVoices.forModel(QwenAudioTtsVoices.MODEL_ID_30_FLASH),
        )
        assertEquals(
            QwenAudioTtsVoices.plus30,
            QwenAudioTtsVoices.forModel(QwenAudioTtsVoices.MODEL_ID_30_PLUS),
        )
    }

    @Test
    fun plus31OffersAllFlash31VoicesWithItsFlagshipVoicesFirst() {
        val plus = QwenAudioTtsVoices.forModel(QwenAudioTtsVoices.MODEL_ID_31_PLUS)
        val flash = QwenAudioTtsVoices.forModel(QwenAudioTtsVoices.MODEL_ID_31_FLASH)
        val flagshipIds = listOf(
            "longanhuan_v3.1",
            "longanlingxin_v3.1",
            "longanfengyue_v3.1",
            "xunanchuan_v3.1",
        )

        assertEquals(flagshipIds, plus.take(flagshipIds.size).map { it.id })
        assertTrue(plus.take(flagshipIds.size).all { it.category == VoiceCategory.Flagship })
        assertEquals(flash.filterNot { it.id in flagshipIds }, plus.drop(flagshipIds.size))
    }

    @Test
    fun everyVoiceIsGroupedIntoACategory() {
        // 选择器按分类分组；漏标的音色会落进没有标题的分组里，这里守住数据完整性。
        val tables = listOf(
            QwenAudioTtsVoices.flash31,
            QwenAudioTtsVoices.plus31,
            QwenAudioTtsVoices.flash30,
            QwenAudioTtsVoices.plus30,
        )

        tables.flatMap { it }.forEach { voice ->
            assertTrue(
                "${voice.id} 缺少分类",
                voice.category != VoiceCategory.Unspecified,
            )
        }
    }

    @Test
    fun voiceIdsAreUniquePerTableAndNotSharedAcrossGenerations() {
        val tables = listOf(
            QwenAudioTtsVoices.flash31,
            QwenAudioTtsVoices.plus31,
            QwenAudioTtsVoices.flash30,
            QwenAudioTtsVoices.plus30,
        )

        tables.forEach { table ->
            assertEquals(table.size, table.map { it.id }.distinct().size)
        }
        // 3.0 与 3.1 的音色 ID 互不相同：跨代际复用同样会被服务端拒绝。
        assertTrue(
            QwenAudioTtsVoices.flash31.map { it.id }.toSet()
                .intersect(QwenAudioTtsVoices.flash30.map { it.id }.toSet())
                .isEmpty(),
        )
    }

    @Test
    fun unknownModelHasNoVoices() {
        assertTrue(QwenAudioTtsVoices.forModel("qwen-audio-9.9-tts-flash").isEmpty())
    }
}
