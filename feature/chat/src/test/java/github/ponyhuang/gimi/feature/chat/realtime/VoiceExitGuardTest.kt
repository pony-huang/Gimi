package github.ponyhuang.gimi.feature.chat.realtime

import github.ponyhuang.gimi.domain.conversation.model.AttachmentCategory
import github.ponyhuang.gimi.domain.conversation.model.DraftAttachment
import github.ponyhuang.gimi.feature.chat.MessageData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceExitGuardTest {

    @Test
    fun idleWithoutDraftEnablesExitAndLeavesPage() {
        val state = RealtimeVoiceUiState(active = false, settingsLocked = false)

        assertTrue(state.isVoiceExitEnabled())
        assertEquals(VoiceBackAction.LeavePage, resolveVoiceBackAction(state))
    }

    @Test
    fun idleWithDraftEnablesExitAndRequestsDiscardConfirmation() {
        val textDraftState = RealtimeVoiceUiState(
            composer = VoiceComposerUiState(draft = MessageData(text = "未发送草稿")),
        )
        val attachmentDraftState = RealtimeVoiceUiState(
            composer = VoiceComposerUiState(
                draft = MessageData(
                    attachments = listOf(
                        DraftAttachment(
                            reference = "file:///tmp/a.pdf",
                            displayName = "a.pdf",
                            mimeType = "application/pdf",
                            sizeBytes = 128,
                            category = AttachmentCategory.DOCUMENT,
                        ),
                    ),
                ),
            ),
        )

        assertTrue(textDraftState.isVoiceExitEnabled())
        assertEquals(VoiceBackAction.ConfirmDiscard, resolveVoiceBackAction(textDraftState))
        assertTrue(attachmentDraftState.isVoiceExitEnabled())
        assertEquals(VoiceBackAction.ConfirmDiscard, resolveVoiceBackAction(attachmentDraftState))
    }

    @Test
    fun activeCallDisablesExitAndBlocksBackUntilHungUp() {
        val state = RealtimeVoiceUiState(active = true, settingsLocked = true)

        assertFalse(state.isVoiceExitEnabled())
        assertEquals(VoiceBackAction.BlockWhileActive, resolveVoiceBackAction(state))
    }

    @Test
    fun activeCallWithOpenEditorCollapsesEditorBeforeBlockingExit() {
        val editingState = RealtimeVoiceUiState(
            active = true,
            settingsLocked = true,
            composer = VoiceComposerUiState(editing = true, draft = MessageData(text = "输入中")),
        )

        assertFalse(editingState.isVoiceExitEnabled())
        assertEquals(VoiceBackAction.CloseInput, resolveVoiceBackAction(editingState))
    }

    @Test
    fun endingOrSubmittingIgnoresBackWithoutPrompting() {
        val endingState = RealtimeVoiceUiState(
            active = true,
            ending = true,
            switching = true,
            settingsLocked = true,
        )
        val submittingState = RealtimeVoiceUiState(
            active = true,
            settingsLocked = true,
            composer = VoiceComposerUiState(editing = true, submitting = true),
        )

        assertFalse(endingState.isVoiceExitEnabled())
        assertEquals(VoiceBackAction.Ignore, resolveVoiceBackAction(endingState))
        assertEquals(VoiceBackAction.Ignore, resolveVoiceBackAction(submittingState))
    }
}
