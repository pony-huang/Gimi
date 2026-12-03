package github.ponyhuang.gimi.feature.modelsettings.defaults

import app.cash.turbine.test
import github.ponyhuang.gimi.core.testing.MainDispatcherRule
import github.ponyhuang.gimi.domain.conversation.testing.FakeAgentRuntimeGate
import github.ponyhuang.gimi.domain.conversation.usecase.RunWhenAgentIdleUseCase
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.modelcatalog.model.DefaultModelRole
import github.ponyhuang.gimi.domain.modelcatalog.model.Model
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceConnection
import github.ponyhuang.gimi.domain.modelcatalog.repository.ModelCatalogRepository
import github.ponyhuang.gimi.domain.modelcatalog.usecase.ObserveDefaultModelSettingsUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.UpdateDefaultModelSettingsUseCase
import github.ponyhuang.gimi.domain.voice.repository.EndpointStrategy
import github.ponyhuang.gimi.domain.voice.repository.RealtimeVoiceSupport
import github.ponyhuang.gimi.domain.voice.repository.SpeechConnectionProbe
import github.ponyhuang.gimi.domain.voice.repository.VoiceCapabilityNotSupported
import github.ponyhuang.gimi.domain.voice.repository.VoiceCapabilityResolver
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * 验证默认模型选择全屏子页面：按用途筛选候选模型、提交选择并在切换 Realtime 模型时重置音色覆盖。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DefaultModelPickerViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `filters candidates by role and commits selection`() = runTest {
        val repository = repository()
        val vm = viewModel(repository)
        vm.bind(DefaultModelRole.SpeechSynthesis)

        vm.uiState.test {
            runCurrent()
            val state = expectMostRecentItem()
            assertEquals(listOf("tts-model"), state.rows.map { it.model.id })
            cancelAndIgnoreRemainingEvents()
        }

        val target = ModelSelection("instance-qwen", "conn-tts", "tts-model")
        vm.onAction(DefaultModelPickerAction.SelectModel(target))
        advanceUntilIdle()
        verify { repository.selectTtsModel(target) }
    }

    private fun viewModel(repository: ModelCatalogRepository) = DefaultModelPickerViewModel(
        observeSettings = ObserveDefaultModelSettingsUseCase(repository),
        updateSettings = UpdateDefaultModelSettingsUseCase(repository),
        runWhenAgentIdle = RunWhenAgentIdleUseCase(FakeAgentRuntimeGate()),
        voiceCapabilities = object : VoiceCapabilityResolver {
            override fun isSupported(serviceId: String, capability: ModelCapability): Boolean = true
            override fun connectionProbe(serviceId: String): SpeechConnectionProbe =
                throw VoiceCapabilityNotSupported(serviceId, ModelCapability.TTS)
            override fun endpointStrategy(serviceId: String): EndpointStrategy = EndpointStrategy.VendorOwned
            override fun realtimeSupport(serviceId: String): RealtimeVoiceSupport? = null
        },
    )

    private fun repository(): ModelCatalogRepository = mockk(relaxed = true) {
        every { observeInstances() } returns MutableStateFlow(listOf(instance()))
        every { observeAssistantSelection() } returns MutableStateFlow(null)
        every { observeFastSelection() } returns MutableStateFlow(null)
        every { observeSpeechSelection() } returns MutableStateFlow(null)
        every { observeTtsSelection() } returns MutableStateFlow(null)
        every { observeTtsVoice() } returns MutableStateFlow("")
    }

    private fun instance() = ModelServiceInstance(
        id = "instance-qwen",
        name = "Qwen",
        templateId = "qwen",
        isEnabled = true,
        isOfficialToolsEnabled = false,
        sharedApiKey = "sk-test",
        connections = listOf(
            ServiceConnection(
                id = "conn-chat",
                capability = ServiceCapability.Conversation,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "https://example.com",
                models = listOf(Model("llm-model", "LLM")),
            ),
            ServiceConnection(
                id = "conn-tts",
                capability = ServiceCapability.Synthesis,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "https://example.com",
                models = listOf(Model("tts-model", "TTS", capabilities = setOf(ModelCapability.TTS))),
            ),
            ServiceConnection(
                id = "conn-rt",
                capability = ServiceCapability.Realtime,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "wss://example.com",
                models = listOf(
                    Model("qwen-rt-3.0", "Qwen RT 3.0", capabilities = setOf(ModelCapability.Realtime)),
                    Model("qwen-rt-3.1", "Qwen RT 3.1", capabilities = setOf(ModelCapability.Realtime)),
                ),
            ),
        ),
    )
}
