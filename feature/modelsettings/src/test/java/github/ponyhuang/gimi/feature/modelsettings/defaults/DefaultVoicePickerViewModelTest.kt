package github.ponyhuang.gimi.feature.modelsettings.defaults

import app.cash.turbine.test
import github.ponyhuang.gimi.core.testing.MainDispatcherRule
import github.ponyhuang.gimi.domain.conversation.testing.FakeAgentRuntimeGate
import github.ponyhuang.gimi.domain.conversation.usecase.RunWhenAgentIdleUseCase
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.modelcatalog.model.Model
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceConnection
import github.ponyhuang.gimi.domain.modelcatalog.repository.ModelCatalogRepository
import github.ponyhuang.gimi.domain.modelcatalog.usecase.ObserveDefaultModelSettingsUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.UpdateDefaultModelSettingsUseCase
import github.ponyhuang.gimi.domain.voice.model.CustomVoice
import github.ponyhuang.gimi.domain.voice.model.CustomVoiceScope
import github.ponyhuang.gimi.domain.voice.model.TtsVoice
import github.ponyhuang.gimi.domain.voice.repository.CustomVoiceRepository
import github.ponyhuang.gimi.domain.voice.repository.EndpointStrategy
import github.ponyhuang.gimi.domain.voice.repository.RealtimeUplink
import github.ponyhuang.gimi.domain.voice.repository.RealtimeVoiceSupport
import github.ponyhuang.gimi.domain.voice.repository.SpeechConnectionProbe
import github.ponyhuang.gimi.domain.voice.repository.TtsVoiceRepository
import github.ponyhuang.gimi.domain.voice.repository.VoiceCapabilityNotSupported
import github.ponyhuang.gimi.domain.voice.repository.VoiceCapabilityResolver
import github.ponyhuang.gimi.domain.voice.repository.VoiceCatalogResolver
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 验证默认模型音色管理与选择页：按厂商+模型隔离自定义音色、无去重添加、删除生效音色自动回退默认。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DefaultVoicePickerViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val ttsSelection = ModelSelection("instance-qwen", "conn-tts", "cosyvoice-v2")
    private val realtimeSelection = ModelSelection("instance-qwen", "conn-realtime", "qwen-audio-3.1-realtime-plus")

    @Test
    fun `adding custom voices binds to current vendor and model without duplicate rejection`() = runTest {
        val customRepo = FakeCustomVoiceRepository()
        val catalog = catalogRepository(ttsSelection = ttsSelection)
        val vm = viewModel(catalog, customRepo)
        advanceUntilIdle()

        vm.onAction(DefaultVoicePickerAction.OpenAddDialog)
        vm.onAction(DefaultVoicePickerAction.ConfirmAdd("clone-01", "我的克隆音色"))
        vm.onAction(DefaultVoicePickerAction.OpenAddDialog)
        vm.onAction(DefaultVoicePickerAction.ConfirmAdd("clone-01", ""))
        advanceUntilIdle()

        vm.uiState.test {
            runCurrent()
            val state = expectMostRecentItem()
            assertEquals(CustomVoiceScope("qwen", "cosyvoice-v2"), state.scope)
            assertFalse(state.isAddDialogOpen)
            assertEquals(2, state.customVoices.size)
            assertEquals("clone-01", state.customVoices[0].effectiveName)
            assertEquals("我的克隆音色", state.customVoices[1].effectiveName)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `deleting active tts custom voice resets selection to model default voice`() = runTest {
        val customRepo = FakeCustomVoiceRepository()
        val added = customRepo.add(CustomVoiceScope("qwen", "cosyvoice-v2"), "clone-active", "正在使用")
        customRepo.add(CustomVoiceScope("qwen", "cosyvoice-v2"), "clone-other", "未选中")
        val ttsVoiceFlow = MutableStateFlow("clone-active")
        val catalog = catalogRepository(ttsSelection = ttsSelection, ttsVoiceFlow = ttsVoiceFlow)
        val vm = viewModel(catalog, customRepo)
        advanceUntilIdle()

        vm.onAction(DefaultVoicePickerAction.RequestDelete(added.uid))
        vm.onAction(DefaultVoicePickerAction.ConfirmDelete)
        advanceUntilIdle()

        // 默认回退到内置列表首个音色 longanlingxin_v3.1
        verify { catalog.selectTtsVoice("longanlingxin_v3.1") }
        assertEquals(listOf("clone-other"), customRepo.customVoices.value.map { it.voiceId })
    }

    @Test
    fun `deleting inactive custom voice preserves current selection`() = runTest {
        val customRepo = FakeCustomVoiceRepository()
        val inactive = customRepo.add(CustomVoiceScope("qwen", "cosyvoice-v2"), "clone-inactive", "")
        val ttsVoiceFlow = MutableStateFlow("longanlingxin_v3.1")
        val catalog = catalogRepository(ttsSelection = ttsSelection, ttsVoiceFlow = ttsVoiceFlow)
        val vm = viewModel(catalog, customRepo)
        advanceUntilIdle()

        vm.onAction(DefaultVoicePickerAction.RequestDelete(inactive.uid))
        vm.onAction(DefaultVoicePickerAction.ConfirmDelete)
        advanceUntilIdle()

        verify(exactly = 0) { catalog.selectTtsVoice(any()) }
        assertTrue(customRepo.customVoices.value.isEmpty())
    }

    private fun viewModel(
        repository: ModelCatalogRepository,
        customVoiceRepository: CustomVoiceRepository,
    ) = DefaultVoicePickerViewModel(
        observeSettings = ObserveDefaultModelSettingsUseCase(repository),
        updateSettings = UpdateDefaultModelSettingsUseCase(repository),
        runWhenAgentIdle = RunWhenAgentIdleUseCase(FakeAgentRuntimeGate()),
        ttsVoiceRepository = mockk<TtsVoiceRepository> {
            coEvery { getVoices(any()) } returns listOf(
                TtsVoice("longanlingxin_v3.1", "龙安灵心", "中文", "女"),
            )
        },
        customVoiceRepository = customVoiceRepository,
        voiceCapabilities = FakeCapabilityResolver,
        voiceCatalog = mockk<VoiceCatalogResolver>(relaxed = true) {
            every { builtInDefaultVoice(any(), any()) } returns null
        },
    )

    private fun catalogRepository(
        ttsSelection: ModelSelection? = null,
        ttsVoiceFlow: MutableStateFlow<String> = MutableStateFlow("longanlingxin_v3.1"),
    ): ModelCatalogRepository = mockk(relaxed = true) {
        every { observeInstances() } returns MutableStateFlow(listOf(qwenInstance()))
        every { observeAssistantSelection() } returns MutableStateFlow(null)
        every { observeFastSelection() } returns MutableStateFlow(null)
        every { observeSpeechSelection() } returns MutableStateFlow(null)
        every { observeTtsSelection() } returns MutableStateFlow(ttsSelection)
        every { observeTtsVoice() } returns ttsVoiceFlow
    }

    private fun qwenInstance() = ModelServiceInstance(
        id = "instance-qwen",
        name = "Qwen",
        templateId = "qwen",
        isEnabled = true,
        isOfficialToolsEnabled = false,
        sharedApiKey = "sk-test",
        connections = listOf(
            ServiceConnection(
                id = "conn-tts",
                capability = ServiceCapability.Synthesis,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "https://example.com",
                models = listOf(Model("cosyvoice-v2", "CosyVoice V2", capabilities = setOf(ModelCapability.TTS))),
            ),
            ServiceConnection(
                id = "conn-realtime",
                capability = ServiceCapability.Realtime,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "wss://example.com",
                models = listOf(
                    Model(
                        "qwen-audio-3.1-realtime-plus",
                        "Qwen Realtime",
                        capabilities = setOf(ModelCapability.Realtime),
                    ),
                ),
            ),
        ),
    )

    private object FakeCapabilityResolver : VoiceCapabilityResolver {
        override fun isSupported(serviceId: String, capability: ModelCapability): Boolean = true
        override fun connectionProbe(serviceId: String): SpeechConnectionProbe =
            throw VoiceCapabilityNotSupported(serviceId, ModelCapability.TTS)
        override fun endpointStrategy(serviceId: String): EndpointStrategy = EndpointStrategy.VendorOwned
        override fun realtimeSupport(serviceId: String): RealtimeVoiceSupport = object : RealtimeVoiceSupport {
            override val serviceId: String = "qwen"
            override val builtInVoices: List<TtsVoice> = emptyList()
            override val uplink: RealtimeUplink = RealtimeUplink(16_000, false)
            override fun voicesFor(modelId: String): List<TtsVoice> =
                listOf(TtsVoice("longanqian_v3.1", "龙安千", null, null))
            override fun defaultVoiceFor(modelId: String): String = "longanqian_v3.1"
        }
    }

    private class FakeCustomVoiceRepository : CustomVoiceRepository {
        private val state = MutableStateFlow<List<CustomVoice>>(emptyList())
        override val customVoices: StateFlow<List<CustomVoice>> = state

        override fun observe(scope: CustomVoiceScope): Flow<List<CustomVoice>> =
            state.map { list -> list.filter { it.scope == scope } }

        override suspend fun add(scope: CustomVoiceScope, voiceId: String, displayName: String): CustomVoice {
            val item = CustomVoice(UUID.randomUUID().toString(), scope, voiceId, displayName)
            state.value = listOf(item) + state.value
            return item
        }

        override suspend fun delete(uid: String) {
            state.value = state.value.filterNot { it.uid == uid }
        }
    }
}
