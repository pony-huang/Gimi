package github.ponyhuang.gimi.data.agent.recommendation

import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.LlmResponse
import com.google.adk.kt.models.Model
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.Part
import github.ponyhuang.gimi.data.agent.AgentContributionRegistry
import github.ponyhuang.gimi.data.agent.AgentModelRuntime
import github.ponyhuang.gimi.data.modelaccess.DefaultAgentLLMModelFactory
import github.ponyhuang.gimi.domain.modelaccess.ModelConfig
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.recommendation.model.RecommendationContext
import github.ponyhuang.gimi.domain.recommendation.model.RecommendationGenerationInput
import github.ponyhuang.gimi.domain.recommendation.model.RecommendationSnapshot
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AgentRecommendationGeneratorTest {
    @Test
    fun missingFastModelDoesNotFallBackToChatModelForFormattedOutput() = runTest {
        val modelFactory = mockk<DefaultAgentLLMModelFactory>()
        every { modelFactory.selectFastModelConfig() } returns null
        val generator = AgentRecommendationGenerator(
            modelFactory = AgentModelRuntime(modelFactory),
            contributionRegistry = mockk<AgentContributionRegistry>(),
        )

        try {
            generator.generate(
                RecommendationGenerationInput(
                    systemInstruction = "",
                    capabilities = emptyList(),
                    context = RecommendationContext(emptyMap()),
                ),
            )
            fail("A fast model is required for formatted recommendations.")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("fast model"))
        }
        verify(exactly = 0) { modelFactory.selectModelConfig(any()) }
    }

    @Test
    fun messagesFastModelGeneratesValidatedRecommendationsOnItsConfiguredConnection() = runTest {
        val config = ModelConfig(
            serviceId = "fast",
            templateId = "deepseek",
            baseType = ApiProtocol.Anthropic,
            modelId = "deepseek-flash",
            apiKey = "key",
            fullBaseUrl = "https://relay.example.com/anthropic",
        )
        val payload = (1..RecommendationSnapshot.RECOMMENDATION_COUNT)
            .joinToString(prefix = """{"recommendations":[""", postfix = "]}") { index ->
                """{"prompt":"Task $index","category":"general"}"""
            }
        val model = mockk<Model>()
        val request = slot<LlmRequest>()
        every { model.generateContent(capture(request), any()) } returns flowOf(
            LlmResponse(content = Content(parts = listOf(Part(text = payload)))),
        )
        val modelFactory = mockk<DefaultAgentLLMModelFactory>()
        every { modelFactory.selectFastModelConfig() } returns config
        every { modelFactory.createModel(config, false, null, false) } returns model
        val generator = AgentRecommendationGenerator(
            modelFactory = AgentModelRuntime(modelFactory),
            contributionRegistry = AgentContributionRegistry(emptySet()),
        )

        val recommendations = generator.generate(
            RecommendationGenerationInput(
                systemInstruction = "",
                capabilities = emptyList(),
                context = RecommendationContext(emptyMap()),
            ),
        )

        assertEquals(RecommendationSnapshot.RECOMMENDATION_COUNT, recommendations.size)
        assertEquals("Task 1", recommendations.first().prompt)
        assertNull(request.captured.config.responseMimeType)
        assertTrue(request.captured.contents.single().parts.single().text.orEmpty().contains("single JSON object"))
    }
}
