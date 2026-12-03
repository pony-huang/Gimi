package github.ponyhuang.gimi.data.conversation.repository

import android.content.Context
import android.content.SharedPreferences
import github.ponyhuang.gimi.domain.conversation.model.Conversation
import github.ponyhuang.gimi.domain.conversation.model.ConversationToolConfiguration
import github.ponyhuang.gimi.domain.conversation.repository.ConversationRepository
import github.ponyhuang.gimi.domain.conversation.repository.NoAvailableAssistantModelException
import github.ponyhuang.gimi.domain.mcp.model.McpServer
import github.ponyhuang.gimi.domain.mcp.repository.McpRepository
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.modelcatalog.model.Model
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceConnection
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelectionCodec
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolFunctionCatalog
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolAvailability
import github.ponyhuang.gimi.domain.modelcatalog.repository.ModelCatalogRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultConversationSessionResolverTest {
    private val selection = ModelSelection("instance", "connection", "model")
    private val conversations = mockk<ConversationRepository>(relaxed = true)
    private val modelCatalog = mockk<ModelCatalogRepository> {
        coEvery { awaitReady() } returns Unit
        every { currentAssistantSelection() } returns selection
        every { currentInstances() } returns listOf(instance())
    }
    private val mcpRepository = mockk<McpRepository>(relaxed = true) {
        every { currentServers() } returns listOf(
            McpServer(id = "mcp", name = "MCP", isEnabled = true),
        )
    }
    private val officialTools = mockk<OfficialToolFunctionCatalog> {
        every { availableTools(any(), any()) } returns listOf(
            OfficialToolAvailability("service_web_search", "service"),
        )
    }
    private var savedOfficialToolDefaults: String? = null
    private val editor = mockk<SharedPreferences.Editor>()
    private val preferences = mockk<SharedPreferences> {
        every { getString(any(), null) } answers { savedOfficialToolDefaults }
        every { edit() } returns editor
    }
    private val context = mockk<Context> {
        every { getSharedPreferences(any(), Context.MODE_PRIVATE) } returns preferences
    }
    private val resolver = resolver()

    init {
        every { editor.putString(any(), any()) } answers {
            savedOfficialToolDefaults = secondArg()
            editor
        }
        every { editor.apply() } returns Unit
    }

    private fun resolver() = DefaultConversationSessionResolver(
        conversations,
        modelCatalog,
        mcpRepository,
        officialTools,
        OfficialToolDefaultsPreferences(context),
    )

    @Test
    fun blankConversationSelectionIsRestoredInNewAndHistoricalConversations() = runTest {
        val toolId = "service_web_search"
        val historical = ConversationToolConfiguration(
            enabledOfficialFunctionIds = mapOf(
                toolId to setOf(ConversationToolConfiguration.ALL_FUNCTIONS_MARKER),
            ),
            thinkingEnabled = false,
        )
        val disabled = historical.copy(enabledOfficialFunctionIds = mapOf(toolId to emptySet()))
        coEvery { conversations.setConversationToolConfiguration(any(), any()) } returns true
        coEvery { conversations.createConversation(any(), true, any()) } returns "new"
        coEvery { conversations.loadMessages("historical") } returns emptyList()
        coEvery { conversations.conversationToolConfiguration("historical") } returns historical

        assertTrue(resolver.saveOfficialFunctionSelection("blank", disabled, toolId, remember = true))
        assertTrue(resolver.saveOfficialFunctionSelection("historical", historical, toolId, remember = false))
        val restored = resolver()

        val newConfiguration = restored.createAndActivate().toolConfiguration
        assertEquals(emptySet<String>(), newConfiguration.enabledOfficialFunctionIds[toolId])
        assertEquals(disabled, restored.activate("historical")?.toolConfiguration)
        coVerify { conversations.setConversationToolConfiguration("historical", disabled) }
    }

    @Test
    fun resolveCurrentOrCreateUsesCurrentConversationModelAndTools() = runTest {
        val tools = ConversationToolConfiguration(
            enabledMcpServerIds = setOf("mcp"),
            enabledOfficialFunctionIds = mapOf(
                "service_web_search" to setOf(ConversationToolConfiguration.ALL_FUNCTIONS_MARKER),
            ),
        )
        coEvery { conversations.lastConversationId() } returns "current"
        coEvery { conversations.loadMessages("current") } returns emptyList()
        coEvery { conversations.activateConversation("current", any()) } returns
            ModelSelectionCodec.encode(selection)
        coEvery { conversations.conversationToolConfiguration("current") } returns tools

        val result = resolver.resolveCurrentOrCreate()

        assertEquals("current", result.sessionId)
        assertEquals(selection, result.modelSelection)
        assertEquals(tools, result.toolConfiguration)
        coVerify(exactly = 0) { conversations.createConversation(any(), any(), any()) }
        coVerify(exactly = 0) { conversations.setConversationModel(any(), any()) }
    }

    @Test
    fun resolveCurrentOrCreateDropsMissingCurrentAndRestoresMostRecent() = runTest {
        coEvery { conversations.lastConversationId() } returns "missing"
        coEvery { conversations.loadMessages("missing") } returns null
        coEvery { conversations.listConversations() } returns listOf(
            Conversation(id = "recent", title = "Recent"),
        )
        coEvery { conversations.loadMessages("recent") } returns emptyList()
        coEvery { conversations.activateConversation("recent", any()) } returns
            ModelSelectionCodec.encode(selection)
        coEvery { conversations.conversationToolConfiguration("recent") } returns
            ConversationToolConfiguration()
        coEvery { conversations.setConversationToolConfiguration(any(), any()) } returns true

        val result = resolver.resolveCurrentOrCreate()

        assertEquals("recent", result.sessionId)
        coVerify { conversations.discardConversationMetadata("missing") }
    }

    @Test
    fun createAndActivateSnapshotsOrdinaryConversationDefaults() = runTest {
        val configuration = slot<ConversationToolConfiguration>()
        coEvery {
            conversations.createConversation(any(), true, capture(configuration))
        } returns "new"

        val result = resolver.createAndActivate()

        assertEquals("new", result.sessionId)
        assertEquals(setOf("mcp"), configuration.captured.enabledMcpServerIds)
        assertEquals(
            setOf(ConversationToolConfiguration.ALL_FUNCTIONS_MARKER),
            configuration.captured.enabledOfficialFunctionIds("service_web_search"),
        )
    }

    @Test
    fun resolveToolConfigurationDoesNotActivateConversation() = runTest {
        coEvery { conversations.conversationToolConfiguration("background") } returns
            ConversationToolConfiguration(enabledMcpServerIds = setOf("mcp"))
        coEvery { conversations.setConversationToolConfiguration(any(), any()) } returns true

        resolver.resolveToolConfiguration("background", selection)

        coVerify(exactly = 0) { conversations.activateConversation(any(), any()) }
    }

    @Test
    fun createWithoutUsableModelThrowsTypedConfigurationFailure() = runTest {
        every { modelCatalog.currentAssistantSelection() } returns null
        every { modelCatalog.currentInstances() } returns emptyList()

        val failure = runCatching { resolver.createAndActivate() }.exceptionOrNull()

        assertTrue(failure is NoAvailableAssistantModelException)
        coVerify(exactly = 0) { conversations.createConversation(any(), any(), any()) }
    }

    private fun instance() = ModelServiceInstance(
        id = "instance",
        name = "Service",
        templateId = "openai",
        isEnabled = true,
        isOfficialToolsEnabled = false,
        sharedApiKey = "key",
        connections = listOf(
            ServiceConnection(
                id = "connection",
                capability = ServiceCapability.Conversation,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "https://example.test",
                models = listOf(Model(id = "model", name = "Model")),
            ),
        ),
    )
}
