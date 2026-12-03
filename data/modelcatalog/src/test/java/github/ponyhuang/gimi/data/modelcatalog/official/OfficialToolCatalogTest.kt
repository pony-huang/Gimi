package github.ponyhuang.gimi.data.modelcatalog.official

import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.modelcatalog.model.CredentialSource
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceConnection
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolBinding
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolIds
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolSupport
import github.ponyhuang.gimi.domain.modelcatalog.repository.AgentModelConfigurationSource
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 官方工具目录门控行为:服务/协议/模型家族三维匹配与厂商声明推导。 */
class OfficialToolCatalogTest {

    private val support = OfficialToolSupport()
    private val registry = catalogFor()

    @Test
    fun webSearchIsDeclaredPerVendorWithUniqueToolIds() {
        val wireToolIds = registry.all
            .filter { it.binding is OfficialToolBinding.ProviderDeclaration }
            .map { it.toolId }

        assertEquals(
            listOf("anthropic_web_search", "minimax_web_search"),
            wireToolIds,
        )
    }

    @Test
    fun openAiCompatibleOnlyServicesDeclareNoProviderNativeTools() {
        // OpenAI 兼容通道只能下发 function 工具，OpenAI/MiMo 的原生联网搜索因此不做声明。
        assertTrue(registry.all.none { it.templateId == "openai" || it.templateId == "mimo" })
        assertTrue(registry.supportedToolIds("openai", ApiProtocol.OpenaiChatcompletions).isEmpty())
        assertTrue(registry.supportedToolIds("mimo", ApiProtocol.OpenaiChatcompletions).isEmpty())
    }

    @Test
    fun providerDeclaredWebSearchUsesTheLocalDeclarationName() {
        // 远端执行的声明统一使用本地专用名，与 GLM 本地函数 `web_search` 区分开；
        // 各协议适配器按这个名字决定下发哪种厂商 wire 形态。
        assertEquals(
            setOf(OfficialToolIds.PROVIDER_WEB_SEARCH),
            registry.all
                .mapNotNull { (it.binding as? OfficialToolBinding.ProviderDeclaration)?.declarationName }
                .toSet(),
        )
    }

    @Test
    fun minimaxImageGenerationExposesTextAndImageFunctions() = runTest {
        assertEquals(
            listOf(
                OfficialToolIds.MINIMAX_TEXT_TO_IMAGE,
                OfficialToolIds.MINIMAX_IMAGE_TO_IMAGE,
            ),
            registry.listFunctions(OfficialToolIds.MINIMAX_IMAGE_GENERATION).map { it.id },
        )
    }

    @Test
    fun minimaxImageGenerationUsesLocalToolsForBothSupportedProtocols() {
        for (protocol in setOf(ApiProtocol.OpenaiChatcompletions, ApiProtocol.Anthropic)) {
            assertEquals(
                listOf(OfficialToolIds.MINIMAX_IMAGE_GENERATION),
                support.specsFor("minimax", protocol, "MiniMax-M2.7")
                    .filter { it.toolId == OfficialToolIds.MINIMAX_IMAGE_GENERATION }
                    .map { it.toolId },
            )
        }
    }

    @Test
    fun minimaxVoiceCloningExposesCloneAndListFunctionsAndCrossModelAvailability() = runTest {
        assertEquals(
            listOf(
                OfficialToolIds.MINIMAX_CLONE_VOICE,
                OfficialToolIds.MINIMAX_LIST_VOICES,
            ),
            registry.listFunctions(OfficialToolIds.MINIMAX_VOICE_CLONING).map { it.id },
        )
        for (protocol in setOf(ApiProtocol.OpenaiChatcompletions, ApiProtocol.Anthropic)) {
            assertTrue(
                support.specsFor("minimax", protocol, "MiniMax-M2.7")
                    .any { it.toolId == OfficialToolIds.MINIMAX_VOICE_CLONING },
            )
        }
        val crossModelCatalog = catalogFor(templateId = "minimax")
        assertTrue(
            crossModelCatalog.availableSpecsFor(
                templateId = "deepseek",
                protocol = ApiProtocol.Anthropic,
                modelId = "deepseek-chat",
            ).any { it.toolId == OfficialToolIds.MINIMAX_VOICE_CLONING },
        )
    }

    @Test
    fun supportedToolIdsMatchServiceAndProtocolOnly() {
        assertEquals(
            setOf("gemini_web_search", "gemini_url_context", "gemini_google_maps"),
            registry.supportedToolIds("gemini", ApiProtocol.Gemini),
        )
        assertEquals(
            setOf("anthropic_web_search"),
            registry.supportedToolIds("anthropic", ApiProtocol.Anthropic),
        )
        // 同一服务换协议不再提供任何声明。
        assertTrue(registry.supportedToolIds("anthropic", ApiProtocol.OpenaiChatcompletions).isEmpty())
        assertTrue(registry.supportedToolIds("openai", ApiProtocol.Gemini).isEmpty())
        assertTrue(registry.supportedToolIds("unknown-template", ApiProtocol.OpenaiChatcompletions).isEmpty())
    }

    @Test
    fun glmSpecNarrowsByModelFamily() {
        assertEquals(
            listOf("glm_web_search"),
            support.specsFor("glm", ApiProtocol.OpenaiChatcompletions, "glm-4.6").map { it.toolId },
        )
        assertEquals(
            listOf("glm_web_search"),
            support.specsFor("glm", ApiProtocol.Anthropic, "glm-4.7").map { it.toolId },
        )
    }

    @Test
    fun similarModelNamesDoNotMatchGlmFamily() {
        // glmatrix、前缀分隔符之外的组合都不应误判为 GLM 家族。
        assertTrue(support.specsFor("glm", ApiProtocol.OpenaiChatcompletions, "glmatrix").isEmpty())
        assertTrue(support.specsFor("glm", ApiProtocol.OpenaiChatcompletions, "other-model").isEmpty())
    }

    @Test
    fun pathPrefixedModelIdsStillMatchFamily() {
        // 带厂商路径前缀的模型 ID(如 Gemini 风格 models/glm-4.6)取最后一段匹配。
        assertEquals(
            listOf("glm_web_search"),
            support.specsFor("glm", ApiProtocol.OpenaiChatcompletions, "models/glm-4.6").map { it.toolId },
        )
    }

    @Test
    fun kimiMatchesBothFamilySpellingsAndProtocols() {
        assertEquals(
            listOf("kimi_web_tools"),
            support.specsFor("kimi", ApiProtocol.OpenaiChatcompletions, "kimi-k2.5").map { it.toolId },
        )
        assertEquals(
            listOf("kimi_web_tools"),
            support.specsFor("kimi", ApiProtocol.Anthropic, "moonshot-v1").map { it.toolId },
        )
        assertFalse(support.specsFor("kimi", ApiProtocol.Gemini, "kimi-k2.5").any { it.toolId == "kimi_web_tools" })
    }

    private fun catalogFor(templateId: String? = null): DefaultOfficialToolFunctionCatalog {
        val instances = if (templateId == null) {
            emptyList()
        } else {
            listOf(
                ModelServiceInstance(
                    id = "instance-$templateId",
                    name = templateId,
                    templateId = templateId,
                    isEnabled = true,
                    isOfficialToolsEnabled = true,
                    sharedApiKey = "key",
                    connections = listOf(
                        ServiceConnection(
                            id = "conn-conversation-1",
                            capability = ServiceCapability.Conversation,
                            protocol = ApiProtocol.OpenaiChatcompletions,
                            endpoint = "https://example.com",
                            credential = CredentialSource.Shared,
                        ),
                    ),
                ),
            )
        }
        val source = mockk<AgentModelConfigurationSource> {
            every { currentInstances() } returns instances
        }
        return DefaultOfficialToolFunctionCatalog(support, source)
    }
}
