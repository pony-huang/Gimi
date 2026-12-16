package github.ponyhuang.gimi.feature.chat

import github.ponyhuang.gimi.domain.conversation.model.ConversationToolConfiguration
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolFunction
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolIds
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ChatAddToChatStateTest {

    @Test
    fun upwardRemainderAtListEndIsConsumedBeforeItReachesSheet() {
        assertEquals(
            -18f,
            consumeAtLowerScrollBoundary(availableY = -18f, canScrollForward = false),
        )
        assertEquals(
            0f,
            consumeAtLowerScrollBoundary(availableY = 18f, canScrollForward = false),
        )
        assertEquals(
            0f,
            consumeAtLowerScrollBoundary(availableY = 0f, canScrollForward = false),
        )
    }

    @Test
    fun upwardMotionBeforeListEndRemainsAvailableToTheList() {
        assertEquals(
            0f,
            consumeAtLowerScrollBoundary(availableY = -18f, canScrollForward = true),
        )
    }

    @Test
    fun enabledOfficialFunctionCountUsesTheMarkerAsAFullSelection() {
        val state = ChatAddToChatState(
            configuration = ConversationToolConfiguration(
                enabledOfficialFunctionIds = mapOf(
                    KIMI_WEB_TOOLS_TOOL_ID to
                        setOf(ConversationToolConfiguration.ALL_FUNCTIONS_MARKER),
                ),
            ),
            officialTools = listOf(
                OfficialToolDescriptor(
                    id = KIMI_WEB_TOOLS_TOOL_ID,
                    functions = listOf(
                        OfficialToolFunction("convert", "convert", "convert formula"),
                        OfficialToolFunction("rethink", "rethink", "rethink formula"),
                    ),
                ),
            ),
        )

        assertEquals(2, state.enabledOfficialFunctionCount(KIMI_WEB_TOOLS_TOOL_ID))
    }

    @Test
    fun allOfficialToolsAndStaticFunctionsHaveLocalizedLabels() {
        val support = OfficialToolSupport()
        support.all.forEach { spec ->
            assertNotNull("Missing label for tool ${spec.toolId}", officialToolLabelRes(spec.toolId))
            spec.staticFunctionIds.forEach { functionId ->
                assertNotNull(
                    "Missing label for function $functionId in tool ${spec.toolId}",
                    officialFunctionLabelRes(spec.toolId, functionId),
                )
            }
        }
        assertEquals(
            R.string.chat_official_tool_qwen_clone_voice,
            officialFunctionLabelRes(OfficialToolIds.QWEN_VOICE_CLONING, OfficialToolIds.QWEN_CLONE_VOICE),
        )
        assertEquals(
            R.string.chat_official_tool_list_voices,
            officialFunctionLabelRes(OfficialToolIds.QWEN_VOICE_CLONING, OfficialToolIds.QWEN_LIST_VOICES),
        )
    }
}

private const val KIMI_WEB_TOOLS_TOOL_ID: String = "kimi_web_tools"
