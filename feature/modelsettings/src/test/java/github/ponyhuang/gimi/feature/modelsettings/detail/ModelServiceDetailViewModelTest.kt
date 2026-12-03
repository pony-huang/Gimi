package github.ponyhuang.gimi.feature.modelsettings.detail

import app.cash.turbine.test
import github.ponyhuang.gimi.core.testing.MainDispatcherRule
import github.ponyhuang.gimi.domain.conversation.testing.FakeAgentRuntimeGate
import github.ponyhuang.gimi.domain.conversation.usecase.RunWhenAgentIdleUseCase
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.modelcatalog.model.DefaultModelRole
import github.ponyhuang.gimi.domain.modelcatalog.model.EndpointPolicy
import github.ponyhuang.gimi.domain.modelcatalog.model.Model
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceDraft
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceTemplate
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolIds
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceCapability
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceConnection
import github.ponyhuang.gimi.domain.modelcatalog.model.ServiceConnectionResult
import github.ponyhuang.gimi.domain.modelcatalog.model.TemplateConnection
import github.ponyhuang.gimi.domain.modelcatalog.repository.ModelCatalogRepository
import github.ponyhuang.gimi.domain.modelcatalog.usecase.DeletionImpactUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.DeleteModelInstanceUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.LoadModelInstanceUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.ObserveModelInstanceUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.RefreshModelCatalogUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.SaveModelInstanceUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.SaveNewModelInstanceUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.SetModelInstanceEnabledUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.SetModelInstanceFileUploadUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.TestModelServiceConnectionUseCase
import github.ponyhuang.gimi.domain.modelcatalog.usecase.UpdateDefaultModelSettingsUseCase
import github.ponyhuang.gimi.domain.modelcatalog.repository.ModelServiceRemoteGateway
import github.ponyhuang.gimi.domain.voice.repository.EndpointStrategy
import github.ponyhuang.gimi.domain.voice.repository.SpeechConnectionProbe
import github.ponyhuang.gimi.domain.voice.repository.VoiceCapabilityNotSupported
import github.ponyhuang.gimi.domain.voice.repository.VoiceCapabilityResolver
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 服务详情编辑器的行为契约：草稿与启停分离、模型确认写回、保存校验与建议流程。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ModelServiceDetailViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun loadingExistingInstanceBuildsDraftFromSavedConnections() = runTest {
        val repository = repository(instances = listOf(openAiInstance()))
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load("instance-openai", null, null))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isNewInstance)
        assertEquals("OpenAI 个人", state.draft?.name)
        assertEquals(
            listOf(ServiceCapability.Conversation, ServiceCapability.Recognition, ServiceCapability.Synthesis, ServiceCapability.Realtime),
            state.draft?.connections?.map { it.capability },
        )
        assertNull(state.baseline?.let { draft -> if (draft == state.draft) null else draft })
        assertFalse(state.isDirty)
        // 已有实例显示启停状态
        assertTrue(state.isEnabled)
    }

    @Test
    fun existingQwenServiceCanEnableVoiceCloning() = runTest {
        val instance = ModelServiceInstance(
            id = "instance-qwen",
            name = "Qwen",
            templateId = "qwen",
            isEnabled = true,
            isOfficialToolsEnabled = false,
            sharedApiKey = "test-key",
            connections = listOf(
                ServiceConnection(
                    id = "qwen-chat",
                    capability = ServiceCapability.Conversation,
                    protocol = ApiProtocol.OpenaiChatcompletions,
                    endpoint = "https://maas.qianwenaiapi.com/compatible-mode/v1",
                    models = listOf(Model("qwen3.7-plus", "Qwen 3.7 Plus")),
                ),
            ),
        )
        val repository = repository(instances = listOf(instance))
        every { repository.template("qwen") } returns null
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load(instance.id, null, null))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue("Qwen must expose the existing vendor tools entry", state.supportsTools)
        assertEquals(OfficialToolIds.QWEN_VOICE_CLONING, state.supportedTools.single().spec.toolId)
        assertFalse(state.draft!!.isOfficialToolsEnabled)

        viewModel.onAction(ModelServiceDetailAction.OpenPage(ServiceEditorPage.OfficialTools))
        viewModel.onAction(ModelServiceDetailAction.OfficialToolsEnabledChanged(true))
        viewModel.onAction(ModelServiceDetailAction.Back)
        viewModel.onAction(ModelServiceDetailAction.Save)
        assertEquals(ServiceEditorPage.Suggestions, viewModel.uiState.value.page)
        viewModel.onAction(ModelServiceDetailAction.SkipSuggestions)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            repository.saveInstance(match { it.instanceId == instance.id && it.isOfficialToolsEnabled })
        }
    }

    @Test
    fun deepSeekConversationProtocolStaysLockedToMessages() = runTest {
        val repository = repository(instances = listOf(deepSeekInstance()))
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load("instance-deepseek", null, null))
        advanceUntilIdle()

        // 接口页只收到一种协议，因此渲染为只读项、没有切换入口
        val editor = viewModel.uiState.value.connections
            .first { it.connection.capability == ServiceCapability.Conversation }
        assertEquals(listOf(ApiProtocol.Anthropic), editor.protocols)
        assertEquals(ApiProtocol.Anthropic, editor.connection.protocol)

        // 即使外部仍发出旧版切换动作，也必须被模板约束挡住
        viewModel.onAction(
            ModelServiceDetailAction.ConnectionProtocolChanged(
                editor.connection.id,
                ApiProtocol.OpenaiChatcompletions,
            ),
        )
        advanceUntilIdle()
        val after = viewModel.uiState.value.connections.first { it.connection.id == editor.connection.id }
        assertEquals(ApiProtocol.Anthropic, after.connection.protocol)
        assertEquals("https://api.deepseek.com/anthropic", after.connection.endpoint)
    }

    @Test
    fun miniMaxConversationProtocolStaysLockedToMessages() = runTest {
        val repository = repository(instances = listOf(miniMaxInstance()))
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load("instance-minimax", null, null))
        advanceUntilIdle()

        // 接口页只收到一种协议，因此渲染为只读项、没有切换入口
        val editor = viewModel.uiState.value.connections
            .first { it.connection.capability == ServiceCapability.Conversation }
        assertEquals(listOf(ApiProtocol.Anthropic), editor.protocols)
        assertEquals(ApiProtocol.Anthropic, editor.connection.protocol)

        // 即使外部仍发出旧版切换动作，也必须被模板约束挡住
        viewModel.onAction(
            ModelServiceDetailAction.ConnectionProtocolChanged(
                editor.connection.id,
                ApiProtocol.OpenaiChatcompletions,
            ),
        )
        advanceUntilIdle()
        val after = viewModel.uiState.value.connections.first { it.connection.id == editor.connection.id }
        assertEquals(ApiProtocol.Anthropic, after.connection.protocol)
        assertEquals("https://api.minimaxi.com/anthropic", after.connection.endpoint)
        // 语音连接仍是厂商自有端点，未受对话协议收紧影响
        assertEquals(
            ApiProtocol.OpenaiChatcompletions,
            viewModel.uiState.value.connections
                .first { it.connection.capability == ServiceCapability.Recognition }
                .connection.protocol,
        )
    }

    @Test
    fun externalEnableChangesSyncWithoutClobberingDirtyDrafts() = runTest {
        val instancesFlow = MutableStateFlow(listOf(openAiInstance()))
        val repository = repository(instances = emptyList(), instancesFlow = instancesFlow)
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load("instance-openai", null, null))
        advanceUntilIdle()

        // 用户开始编辑但未保存
        viewModel.onAction(ModelServiceDetailAction.NameChanged("改过的名字"))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isDirty)

        // 外部停用：启停显示状态跟随仓库，草稿不被覆盖
        instancesFlow.value = listOf(openAiInstance().copy(isEnabled = false))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isEnabled)
        assertEquals("改过的名字", state.draft?.name)
        assertTrue(state.isDirty)
    }

    @Test
    fun confirmingModelSelectionWritesWorkingSetBackIntoDraft() = runTest {
        val repository = repository(instances = listOf(openAiInstance()))
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load("instance-openai", null, null))
        advanceUntilIdle()

        val conversationKey = viewModel.uiState.value.candidates
            .first { it.capability == ServiceCapability.Conversation }.key
        viewModel.onAction(ModelServiceDetailAction.OpenPage(ServiceEditorPage.Models))
        viewModel.onAction(ModelServiceDetailAction.ToggleModel(conversationKey))
        viewModel.onAction(ModelServiceDetailAction.ConfirmModels)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(ServiceEditorPage.Detail, state.page)
        assertEquals(
            emptyList<String>(),
            state.draft?.conversationConnection?.models?.map { it.id },
        )
        assertTrue(state.isDirty)
    }

    @Test
    fun selectAllAddsMatchingModelsAndKeepsSelectionsOutsideTheSearch() = runTest {
        val viewModel = createViewModel(repository(instances = listOf(openAiInstance())))
        viewModel.onAction(ModelServiceDetailAction.Load("instance-openai", null, null))
        advanceUntilIdle()
        viewModel.onAction(ModelServiceDetailAction.OpenPage(ServiceEditorPage.Models))

        val candidates = viewModel.uiState.value.candidates
        val conversationKey = candidates.single { it.model.id == "gpt-4.1" }.key
        val recognitionKey = candidates.single { it.model.id == "whisper-1" }.key
        viewModel.onAction(ModelServiceDetailAction.ToggleModel(recognitionKey))
        viewModel.onAction(ModelServiceDetailAction.ModelQueryChanged(" GPT "))
        viewModel.onAction(ModelServiceDetailAction.SelectCategory(ServiceCapability.Recognition))
        viewModel.onAction(ModelServiceDetailAction.SelectAllVisibleModels)
        assertEquals(setOf(conversationKey), viewModel.uiState.value.pendingModelKeys)

        viewModel.onAction(ModelServiceDetailAction.ModelQueryChanged(" WHISPER "))
        viewModel.onAction(ModelServiceDetailAction.SelectAllVisibleModels)
        assertEquals(setOf(conversationKey, recognitionKey), viewModel.uiState.value.pendingModelKeys)
    }

    @Test
    fun backFromSubPageReturnsToDetailInsteadOfClosingEditor() = runTest {
        val repository = repository(instances = listOf(openAiInstance()))
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load("instance-openai", null, null))
        advanceUntilIdle()

        // 子页返回是编辑器内部层级：停在详情页，不得发 Close 让宿主把详情弹栈回服务列表。
        listOf(
            ServiceEditorPage.Connections,
            ServiceEditorPage.Models,
            ServiceEditorPage.OfficialTools,
        ).forEach { page ->
            viewModel.onAction(ModelServiceDetailAction.OpenPage(page))
            assertEquals(page, viewModel.uiState.value.page)
            viewModel.onAction(ModelServiceDetailAction.Back)
            advanceUntilIdle()
            assertEquals(ServiceEditorPage.Detail, viewModel.uiState.value.page)
            assertFalse(viewModel.uiState.value.isClosing)
        }
    }

    @Test
    fun savingExistingInstanceRebasesBaselineSoBackDoesNotPromptDiscard() = runTest {
        val repository = repository(instances = listOf(openAiInstance()))
        // 假仓库的保存像真实存储一样把草稿写回实例流（归一化后的已保存状态）。
        val flow = repository.observeInstances() as MutableStateFlow
        coEvery { repository.saveInstance(any()) } answers {
            val draft = firstArg<ModelServiceDraft>()
            flow.value = flow.value.map { instance ->
                if (instance.id == draft.instanceId) {
                    instance.copy(
                        name = draft.name.trim(),
                        sharedApiKey = draft.sharedApiKey.trim(),
                        connections = draft.connections,
                    )
                } else {
                    instance
                }
            }
            true
        }
        val viewModel = createViewModel(repository)
        // 默认分配已配置：保存直达，不进用途建议页。
        val configuredSelection = ModelSelection("instance-openai", "conn-conversation", "gpt-4.1")
        every { repository.currentAssistantSelection() } returns configuredSelection
        every { repository.currentFastSelection() } returns configuredSelection
        every { repository.currentSpeechSelection() } returns configuredSelection
        every { repository.currentTtsSelection() } returns configuredSelection
        viewModel.onAction(ModelServiceDetailAction.Load("instance-openai", null, null))
        advanceUntilIdle()

        viewModel.onAction(ModelServiceDetailAction.NameChanged("改过的名字"))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isDirty)

        viewModel.onAction(ModelServiceDetailAction.Save)
        advanceUntilIdle()

        // 保存成功后就地收编：草稿与基线一致，返回不再误报「放弃未保存的修改」。
        val state = viewModel.uiState.value
        assertFalse(state.isDirty)
        assertEquals(state.baseline, state.draft)
        assertEquals("改过的名字", state.draft?.name)
    }

    @Test
    fun saveRequiresAtLeastOneSelectedModel() = runTest {
        val repository = repository(instances = listOf(openAiInstance()))
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load("instance-openai", null, null))
        advanceUntilIdle()

        // 清空全部已选模型后保存：被校验拒绝，不触发仓库写入
        val allKeys = viewModel.uiState.value.candidates.map { it.key }
        viewModel.onAction(ModelServiceDetailAction.OpenPage(ServiceEditorPage.Models))
        allKeys.forEach { key -> viewModel.onAction(ModelServiceDetailAction.ToggleModel(key)) }
        viewModel.onAction(ModelServiceDetailAction.ConfirmModels)
        viewModel.onAction(ModelServiceDetailAction.Save)
        advanceUntilIdle()

        assertEquals(R_error, viewModel.uiState.value.errorRes)
        coVerify(exactly = 0) { repository.saveInstance(any()) }
    }

    @Test
    fun savingNewInstanceFromRoleOriginSkipsSuggestions() = runTest {
        val repository = repository(instances = emptyList())
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load(null, "openai", DefaultModelRole.SpeechRecognition))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.isNewInstance)
        assertEquals("OpenAI", state.draft?.name)
        viewModel.onAction(ModelServiceDetailAction.SharedApiKeyChanged("sk-key"))
        // 选择对话模型，使保存通过结构校验
        val conversationKey = viewModel.uiState.value.candidates
            .first { it.capability == ServiceCapability.Conversation }.key
        viewModel.onAction(ModelServiceDetailAction.OpenPage(ServiceEditorPage.Models))
        viewModel.onAction(ModelServiceDetailAction.ToggleModel(conversationKey))
        viewModel.onAction(ModelServiceDetailAction.ConfirmModels)
        // 用途来源流程：直接保存，不进入建议确认页
        viewModel.onAction(ModelServiceDetailAction.Save)
        advanceUntilIdle()

        assertEquals(ServiceEditorPage.Detail, viewModel.uiState.value.page)
        coVerify(exactly = 1) { repository.saveNewInstance(any()) }
        // 用途分配由宿主回到选择器后由用户确认一次，保存流程不代写
        coVerify(exactly = 0) { repository.selectSpeechModel(any()) }
    }

    @Test
    fun ordinaryAddShowsEmptyRoleSuggestionsBeforeSaving() = runTest {
        val repository = repository(instances = emptyList(), allDefaultsEmpty = true)
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load(null, "openai", null))
        advanceUntilIdle()

        viewModel.onAction(ModelServiceDetailAction.SharedApiKeyChanged("sk-key"))
        // 选择一个识别模型，让识别角色出现建议
        val recognitionKey = viewModel.uiState.value.candidates
            .first { it.capability == ServiceCapability.Recognition }.key
        viewModel.onAction(ModelServiceDetailAction.OpenPage(ServiceEditorPage.Models))
        viewModel.onAction(ModelServiceDetailAction.ToggleModel(recognitionKey))
        viewModel.onAction(ModelServiceDetailAction.ConfirmModels)
        viewModel.onAction(ModelServiceDetailAction.Save)
        advanceUntilIdle()

        // 建议确认页展示空用途建议：对话模型同时建议助手与快速角色
        val state = viewModel.uiState.value
        assertEquals(ServiceEditorPage.Suggestions, state.page)
        assertEquals(
            setOf(DefaultModelRole.Assistant, DefaultModelRole.Fast),
            state.suggestions.orEmpty().map { it.role }.toSet(),
        )

        // 确认后保存服务并把建议写入默认分配
        coEvery { repository.saveNewInstance(any()) } answers {
            val draft = firstArg<ModelServiceDraft>()
            ModelServiceInstance(
                id = "instance-new", name = draft.name, templateId = draft.templateId,
                isEnabled = true, isOfficialToolsEnabled = draft.isOfficialToolsEnabled,
                sharedApiKey = draft.sharedApiKey, connections = draft.connections,
            )
        }
        // SharedFlow(replay=0)：先订阅再触发，保证保存事件不丢
        val collected = mutableListOf<ModelServiceDetailEffect>()
        val collector = launch { viewModel.effects.collect { collected += it } }
        viewModel.onAction(ModelServiceDetailAction.ConfirmSuggestions)
        advanceUntilIdle()
        collector.cancelAndJoin()

        coVerify(exactly = 1) { repository.saveNewInstance(any()) }
        coVerify(exactly = 1) { repository.selectAssistantModel(any()) }
        val saved = collected.filterIsInstance<ModelServiceDetailEffect.Saved>().single()
        assertEquals("instance-new", saved.instanceId)
        assertTrue(saved.popToServiceList)
    }

    @Test
    fun draftSaveDoesNotCarryEnabledState() = runTest {
        val repository = repository(instances = listOf(openAiInstance().copy(isEnabled = false)))
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load("instance-openai", null, null))
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isEnabled)

        viewModel.onAction(ModelServiceDetailAction.NameChanged("编辑停用的服务"))
        // 普通编辑保存先进建议确认页（fixture 的默认引用为空）
        viewModel.onAction(ModelServiceDetailAction.Save)
        advanceUntilIdle()
        assertEquals(ServiceEditorPage.Suggestions, viewModel.uiState.value.page)
        viewModel.onAction(ModelServiceDetailAction.ConfirmSuggestions)
        advanceUntilIdle()

        // 草稿保存不携带启停状态：仓库读取存储中的最新值（false 保持不变）
        coVerify(exactly = 1) { repository.saveInstance(any()) }
        // 草稿类型本身不含 isEnabled 字段；启停通过独立入口提交
        coVerify(exactly = 0) { repository.setInstanceEnabled(any(), any()) }
    }

    @Test
    fun fileUploadChangeWritesThroughInstanceRepository() = runTest {
        val repository = repository(instances = listOf(deepSeekInstance()))
        coEvery { repository.setFileUploadEnabled(any(), any()) } returns true
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load("instance-deepseek", null, null))
        advanceUntilIdle()

        viewModel.onAction(ModelServiceDetailAction.FileUploadChanged(true))
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.setFileUploadEnabled("instance-deepseek", true) }
        assertNull(viewModel.uiState.value.errorRes)
    }

    @Test
    fun fileUploadChangeFailureSurfacesWriteFailed() = runTest {
        val repository = repository(instances = listOf(deepSeekInstance()))
        coEvery { repository.setFileUploadEnabled(any(), any()) } throws java.io.IOException("disk full")
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load("instance-deepseek", null, null))
        advanceUntilIdle()

        viewModel.onAction(ModelServiceDetailAction.FileUploadChanged(true))
        advanceUntilIdle()

        // 写盘失败上抛被 VM 捕获：反馈「操作失败」而不是让异常穿出协程。
        assertEquals(github.ponyhuang.gimi.feature.modelsettings.R.string.modelsettings_write_failed, viewModel.uiState.value.errorRes)
    }

    @Test
    fun newDraftFileUploadChangeUpdatesDraftAndPersistsOnSave() = runTest {
        val repository = repository(instances = emptyList())
        coEvery { repository.saveNewInstance(any()) } answers {
            val draft = firstArg<ModelServiceDraft>()
            ModelServiceInstance(
                id = "instance-deepseek-new",
                name = draft.name,
                templateId = draft.templateId,
                isEnabled = true,
                isOfficialToolsEnabled = draft.isOfficialToolsEnabled,
                isFileUploadEnabled = draft.isFileUploadEnabled,
                sharedApiKey = draft.sharedApiKey,
                connections = draft.connections,
            )
        }
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load(null, "deepseek", null))
        advanceUntilIdle()

        // 新建草稿初始关
        assertFalse(viewModel.uiState.value.isFileUploadEnabled)
        assertFalse(viewModel.uiState.value.draft?.isFileUploadEnabled == true)

        viewModel.onAction(ModelServiceDetailAction.SharedApiKeyChanged("sk-deepseek-key"))
        viewModel.onAction(ModelServiceDetailAction.OpenPage(ServiceEditorPage.Models))
        viewModel.onAction(ModelServiceDetailAction.ConfirmModels)

        // 切换开启：不直接写仓库（无实例 ID），仅更新草稿与 UI 状态
        viewModel.onAction(ModelServiceDetailAction.FileUploadChanged(true))
        advanceUntilIdle()

        coVerify(exactly = 0) { repository.setFileUploadEnabled(any(), any()) }
        assertTrue(viewModel.uiState.value.isFileUploadEnabled)
        assertTrue(viewModel.uiState.value.draft?.isFileUploadEnabled == true)
        assertTrue(viewModel.uiState.value.isDirty)

        // 提交保存：草稿携带 isFileUploadEnabled = true 落盘
        viewModel.onAction(ModelServiceDetailAction.Save)
        advanceUntilIdle()
        assertEquals(ServiceEditorPage.Suggestions, viewModel.uiState.value.page)
        viewModel.onAction(ModelServiceDetailAction.ConfirmSuggestions)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            repository.saveNewInstance(match { it.templateId == "deepseek" && it.isFileUploadEnabled })
        }
        assertTrue(viewModel.uiState.value.isFileUploadEnabled)
    }

    @Test
    fun independentEnableCommitDoesNotWaitForDraftSave() = runTest {
        val repository = repository(instances = listOf(openAiInstance()))
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load("instance-openai", null, null))
        advanceUntilIdle()

        viewModel.onAction(ModelServiceDetailAction.EnabledChanged(false))
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.setInstanceEnabled("instance-openai", false) }
        coVerify(exactly = 0) { repository.saveInstance(any()) }
    }

    @Test
    fun deletingShowsImpactThenClearsThroughRepository() = runTest {
        val repository = repository(instances = listOf(openAiInstance()))
        coEvery { repository.deletionImpact("instance-openai") } returns github.ponyhuang.gimi.domain.modelcatalog.model.DeletionImpact(
            roles = listOf(DefaultModelRole.Assistant),
            hasTtsVoiceBinding = true,
        )
        val viewModel = createViewModel(repository)
        viewModel.onAction(ModelServiceDetailAction.Load("instance-openai", null, null))
        advanceUntilIdle()

        viewModel.onAction(ModelServiceDetailAction.RequestDelete)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.deletionImpact?.hasImpact == true)

        viewModel.onAction(ModelServiceDetailAction.ConfirmDelete)
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.deleteInstance("instance-openai") }
    }

    @Test
    fun connectionTestResultIsInvalidatedByDraftEdits() = runTest {
        val repository = repository(instances = listOf(openAiInstance()))
        val gateway = mockk<ModelServiceRemoteGateway> {
            coEvery { validateConnection(any()) } returns ServiceConnectionResult.Succeeded
        }
        val viewModel = createViewModel(repository, gateway)
        viewModel.onAction(ModelServiceDetailAction.Load("instance-openai", null, null))
        advanceUntilIdle()

        viewModel.onAction(ModelServiceDetailAction.TestConnection("conn-conversation"))
        advanceUntilIdle()
        val editor = viewModel.uiState.value.connections.first { it.connection.id == "conn-conversation" }
        assertTrue(editor.test.isApplicable(viewModel.uiState.value.connectionTestVersion))
        assertEquals(ServiceConnectionResult.Succeeded, editor.test.result)

        // 修改草稿端点后旧结果不再适用
        viewModel.onAction(
            ModelServiceDetailAction.ConnectionEndpointChanged("conn-conversation", "https://relay.example.com"),
        )
        advanceUntilIdle()
        val staleEditor = viewModel.uiState.value.connections.first { it.connection.id == "conn-conversation" }
        assertFalse(staleEditor.test.isApplicable(viewModel.uiState.value.connectionTestVersion))
    }

    private fun createViewModel(
        repository: ModelCatalogRepository,
        gateway: ModelServiceRemoteGateway = mockk(),
    ): ModelServiceDetailViewModel {
        val voiceCapabilities = object : VoiceCapabilityResolver {
            override fun isSupported(templateId: String, capability: ModelCapability): Boolean = true
            override fun connectionProbe(templateId: String): SpeechConnectionProbe =
                throw VoiceCapabilityNotSupported(templateId, ModelCapability.TTS)
            override fun endpointStrategy(templateId: String): EndpointStrategy = EndpointStrategy.VendorOwned
            override fun realtimeSupport(templateId: String) = null
        }
        return ModelServiceDetailViewModel(
            officialToolSupport = github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolSupport(),
            modelCatalog = repository,
            loadInstance = LoadModelInstanceUseCase(repository),
            observeInstance = ObserveModelInstanceUseCase(repository),
            saveNewInstance = SaveNewModelInstanceUseCase(repository),
            saveInstance = SaveModelInstanceUseCase(repository),
            setInstanceEnabled = SetModelInstanceEnabledUseCase(repository),
            setFileUploadEnabled = SetModelInstanceFileUploadUseCase(repository),
            deleteInstance = DeleteModelInstanceUseCase(repository),
            deletionImpact = DeletionImpactUseCase(repository),
            updateDefaults = UpdateDefaultModelSettingsUseCase(repository),
            testConnection = TestModelServiceConnectionUseCase(gateway),
            fetchCatalog = RefreshModelCatalogUseCase(gateway),
            runWhenAgentIdle = RunWhenAgentIdleUseCase(FakeAgentRuntimeGate()),
            voiceCapabilities = voiceCapabilities,
        )
    }

    private fun repository(
        instances: List<ModelServiceInstance>,
        instancesFlow: MutableStateFlow<List<ModelServiceInstance>>? = null,
        allDefaultsEmpty: Boolean = true,
    ): ModelCatalogRepository {
        val flow = instancesFlow ?: MutableStateFlow(instances)
        return mockk(relaxed = true) {
            coEvery { awaitReady() } returns Unit
            every { observeInstances() } returns flow
            every { observeInstance(any()) } answers {
                val id = firstArg<String>()
                flow.map { list -> list.firstOrNull { it.id == id } }
            }
            every { observeLoadState() } returns MutableStateFlow(
                github.ponyhuang.gimi.domain.modelcatalog.model.CatalogLoadState.Ready,
            )
            every { observeTemplates() } returns MutableStateFlow(
                listOf(template(), deepSeekTemplate(), miniMaxTemplate()),
            )
            every { template("openai") } returns template()
            every { template("deepseek") } returns deepSeekTemplate()
            every { template("minimax") } returns miniMaxTemplate()
            every { currentInstances() } returns flow.value
            every { currentInstance(any()) } answers {
                flow.value.firstOrNull { it.id == firstArg<String>() }
            }
            every { currentAssistantSelection() } returns null
            every { currentFastSelection() } returns null
            every { currentSpeechSelection() } returns null
            every { currentTtsSelection() } returns null
            every { observeAssistantSelection() } returns MutableStateFlow(null)
            every { observeFastSelection() } returns MutableStateFlow(null)
            every { observeSpeechSelection() } returns MutableStateFlow(null)
            every { observeTtsSelection() } returns MutableStateFlow(null)
            every { observeTtsVoice() } returns MutableStateFlow("")
            coEvery { saveNewInstance(any()) } returns null
            coEvery { saveInstance(any()) } returns true
            coEvery { setInstanceEnabled(any(), any()) } returns true
            coEvery { deleteInstance(any()) } returns true
            coEvery { deletionImpact(any()) } answers {
                github.ponyhuang.gimi.domain.modelcatalog.model.DeletionImpact(emptyList(), false)
            }
        }
    }

    private fun template() = ModelServiceTemplate(
        id = "openai",
        name = "OpenAI",
        connections = listOf(
            TemplateConnection(
                capability = ServiceCapability.Conversation,
                protocols = listOf(ApiProtocol.OpenaiChatcompletions),
                defaultEndpoints = mapOf(ApiProtocol.OpenaiChatcompletions to "https://api.openai.com/v1"),
                endpointPolicy = EndpointPolicy.UserConfigured,
                endpointSchemes = setOf("http", "https"),
                catalog = listOf(Model("gpt-4.1", "gpt-4.1")),
            ),
            TemplateConnection(
                capability = ServiceCapability.Recognition,
                protocols = listOf(ApiProtocol.OpenaiChatcompletions),
                defaultEndpoints = mapOf(ApiProtocol.OpenaiChatcompletions to "https://api.openai.com/v1"),
                endpointPolicy = EndpointPolicy.VendorManaged,
                endpointSchemes = setOf("http", "https"),
                catalog = listOf(Model("whisper-1", "whisper-1", capabilities = setOf(ModelCapability.STT))),
            ),
            TemplateConnection(
                capability = ServiceCapability.Synthesis,
                protocols = listOf(ApiProtocol.OpenaiChatcompletions),
                defaultEndpoints = mapOf(ApiProtocol.OpenaiChatcompletions to "https://api.openai.com/v1"),
                endpointPolicy = EndpointPolicy.VendorManaged,
                endpointSchemes = setOf("http", "https"),
            ),
            TemplateConnection(
                capability = ServiceCapability.Realtime,
                protocols = listOf(ApiProtocol.OpenaiChatcompletions),
                defaultEndpoints = mapOf(ApiProtocol.OpenaiChatcompletions to "wss://api.openai.com/v1/realtime"),
                endpointPolicy = EndpointPolicy.VendorManaged,
                endpointSchemes = setOf("wss"),
            ),
        ),
    )

    private fun openAiInstance() = ModelServiceInstance(
        id = "instance-openai",
        name = "OpenAI 个人",
        templateId = "openai",
        isEnabled = true,
        isOfficialToolsEnabled = true,
        sharedApiKey = "sk-key",
        connections = listOf(
            ServiceConnection(
                id = "conn-conversation",
                capability = ServiceCapability.Conversation,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "https://api.openai.com/v1",
                models = listOf(Model("gpt-4.1", "gpt-4.1")),
            ),
            ServiceConnection(
                id = "conn-recognition",
                capability = ServiceCapability.Recognition,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "https://api.openai.com/v1",
                models = listOf(Model("whisper-1", "whisper-1", capabilities = setOf(ModelCapability.STT))),
            ),
            ServiceConnection(
                id = "conn-synthesis",
                capability = ServiceCapability.Synthesis,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "https://api.openai.com/v1",
            ),
            ServiceConnection(
                id = "conn-realtime",
                capability = ServiceCapability.Realtime,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "wss://api.openai.com/v1/realtime",
            ),
        ),
    )

    /** 对话只开放 Anthropic Messages 协议的厂商模板（DeepSeek / MiniMax）。 */
    private fun deepSeekTemplate() = ModelServiceTemplate(
        id = "deepseek",
        name = "DeepSeek",
        connections = listOf(
            TemplateConnection(
                capability = ServiceCapability.Conversation,
                protocols = listOf(ApiProtocol.Anthropic),
                defaultEndpoints = mapOf(ApiProtocol.Anthropic to "https://api.deepseek.com/anthropic"),
                endpointPolicy = EndpointPolicy.UserConfigured,
                endpointSchemes = setOf("http", "https"),
                catalog = listOf(Model("deepseek-chat", "deepseek-chat")),
            ),
        ),
    )

    private fun deepSeekInstance() = ModelServiceInstance(
        id = "instance-deepseek",
        name = "DeepSeek",
        templateId = "deepseek",
        isEnabled = true,
        isOfficialToolsEnabled = true,
        sharedApiKey = "sk-key",
        connections = listOf(
            ServiceConnection(
                id = "conn-deepseek-conversation",
                capability = ServiceCapability.Conversation,
                protocol = ApiProtocol.Anthropic,
                endpoint = "https://api.deepseek.com/anthropic",
                models = listOf(Model("deepseek-chat", "deepseek-chat")),
            ),
        ),
    )

    /** MiniMax 模板：对话固定 Messages，语音仍是厂商自有的 OpenAI 兼容端点。 */
    private fun miniMaxTemplate() = ModelServiceTemplate(
        id = "minimax",
        name = "MiniMax",
        connections = listOf(
            TemplateConnection(
                capability = ServiceCapability.Conversation,
                protocols = listOf(ApiProtocol.Anthropic),
                defaultEndpoints = mapOf(
                    ApiProtocol.OpenaiChatcompletions to "https://api.minimaxi.com/v1",
                    ApiProtocol.Anthropic to "https://api.minimaxi.com/anthropic",
                ),
                endpointPolicy = EndpointPolicy.UserConfigured,
                endpointSchemes = setOf("http", "https"),
                catalog = listOf(Model("MiniMax-M2.7", "MiniMax-M2.7")),
            ),
            TemplateConnection(
                capability = ServiceCapability.Recognition,
                protocols = listOf(ApiProtocol.OpenaiChatcompletions),
                defaultEndpoints = mapOf(ApiProtocol.OpenaiChatcompletions to "https://api.minimaxi.com/v1"),
                endpointPolicy = EndpointPolicy.VendorManaged,
                endpointSchemes = setOf("http", "https"),
            ),
        ),
    )

    private fun miniMaxInstance() = ModelServiceInstance(
        id = "instance-minimax",
        name = "MiniMax",
        templateId = "minimax",
        isEnabled = true,
        isOfficialToolsEnabled = true,
        sharedApiKey = "sk-key",
        connections = listOf(
            ServiceConnection(
                id = "conn-minimax-conversation",
                capability = ServiceCapability.Conversation,
                protocol = ApiProtocol.Anthropic,
                endpoint = "https://api.minimaxi.com/anthropic",
                models = listOf(Model("MiniMax-M2.7", "MiniMax-M2.7")),
            ),
            ServiceConnection(
                id = "conn-minimax-recognition",
                capability = ServiceCapability.Recognition,
                protocol = ApiProtocol.OpenaiChatcompletions,
                endpoint = "https://api.minimaxi.com/v1",
            ),
        ),
    )

    private companion object {
        const val R_error = github.ponyhuang.gimi.feature.modelsettings.R.string.modelsettings_invalid_connection
    }
}
