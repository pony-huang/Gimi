package github.ponyhuang.gimi.data.agent.a2ui

import com.google.adk.kt.agents.LlmAgent
import com.google.adk.kt.models.*
import com.google.adk.kt.sessions.InMemorySessionService
import com.google.adk.kt.sessions.SessionKey
import com.google.adk.kt.types.*
import github.ponyhuang.gimi.data.agent.*
import github.ponyhuang.gimi.data.agent.conversation.AdkChatAgentRepository
import github.ponyhuang.gimi.domain.a2ui.*
import github.ponyhuang.gimi.domain.conversation.model.ToolAccessMode
import github.ponyhuang.gimi.domain.conversation.repository.ToolAccessRepository
import github.ponyhuang.gimi.domain.conversation.runtime.AgentSessionIdentity
import github.ponyhuang.gimi.domain.modelcatalog.model.ApiProtocol
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import github.ponyhuang.gimi.domain.modelaccess.ModelConfig
import github.ponyhuang.gimi.domain.modelaccess.toRuntimeMetadata

/** 真实 Runner 的异步交付、取消与归档回归，避免主 Agent 等待及后台付费调用泄漏。 */
class A2uiAsyncCreateTest {
    private val key = SessionKey(AgentChatRunner.APP_NAME, AgentSessionIdentity.DEFAULT_USER_ID, "chat")
    private val protocol = object : A2uiProtocol {
        override suspend fun validate(document: A2uiDocument, capabilities: A2uiCapabilities) = Unit
        override fun replay(records: List<A2uiRecord>) = records.filterIsInstance<A2uiRecord.Revision>().map { it.document }
    }

    @Test
    fun fixedAndComposedCardsReachChatWithoutRequestingTheUiModel() = runTest {
        val inputs = listOf(
            mapOf("intent" to "create", "template_id" to "device_controls"),
            mapOf(
                "intent" to "create",
                "components" to """[{"id":"root","component":"Column","children":["volume","torch","button"]},{"id":"volume","component":"MediaVolumeSlider"},{"id":"torch","component":"FlashlightSwitch"},{"id":"button","component":"Button","child":"label","action":{"event":{"name":"meeting_volume"}}},{"id":"label","component":"Text","text":"Meeting volume"}]""",
            ),
        )
        for (input in inputs) {
            val execution = execution(InMemorySessionService(), createArgs = input) { error("Unexpected UI model request") }
            val documents = execution.send("show controls", emptyList()).toList()
                .flatMap { it.functionResponses }.mapNotNull { it.a2uiDocument }
            assertEquals(1, documents.size)
            assertTrue(documents.single().messages.last().contains("FlashlightSwitch"))
            if ("components" in input) assertTrue(documents.single().messages.last().contains("meeting_volume"))
        }
    }

    @Test
    fun voiceClonePresetTemplateRendersDirectlyWithOptionalPrefillWithoutUiModel() = runTest {
        val execution = execution(
            InMemorySessionService(),
            createArgs = mapOf(
                "intent" to "create",
                "template_id" to "voice_clone",
                "data" to """{"voiceId":"voice_prefill_01","previewText":"测试试听","noiseReduction":true}""",
            ),
        ) { error("Unexpected UI model request") }

        val documents = execution.send("clone my voice", emptyList()).toList()
            .flatMap { it.functionResponses }.mapNotNull { it.a2uiDocument }
        assertEquals(1, documents.size)
        val joined = documents.single().messages.joinToString("\n")
        assertTrue(joined.contains("VoiceCloneCard"))
        assertTrue(joined.contains("voice_prefill_01"))
        assertTrue(joined.contains("测试试听"))
        assertTrue(joined.contains("\"noiseReduction\":true"))
        assertTrue(joined.contains("\"submitted\":false"))
    }

    @Test
    fun qwenVoiceClonePresetUsesNativeTargetModelAndQwenFormBindings() = runTest {
        val execution = execution(
            InMemorySessionService(),
            createArgs = mapOf(
                "intent" to "create",
                "template_id" to "qwen_voice_clone",
                "data" to """{"prefix":"host1","targetModel":"qwen-audio-3.1-realtime-plus"}""",
            ),
        ) { error("Unexpected UI model request") }

        val documents = execution.send("clone a Qwen voice", emptyList()).toList()
            .flatMap { it.functionResponses }.mapNotNull { it.a2uiDocument }
        val messages = documents.single().messages.joinToString("\n")
        assertTrue(messages.contains("\"provider\":\"qwen\""))
        assertTrue(messages.contains("\"path\":\"/prefix\""))
        assertTrue(messages.contains("\"path\":\"/targetModel\""))
        assertTrue(messages.contains("\"targetModel\":\"qwen-audio-3.1-realtime-plus\""))
        assertFalse(messages.contains("promptAudioPath"))
    }

    @Test
    fun invalidCompositionCanBeCorrectedOnceWithoutCallingTheUiModel() = runTest {
        val execution = execution(
            InMemorySessionService(),
            createArgs = mapOf("intent" to "create", "components" to "{}"),
            repairArgs = mapOf("intent" to "create",
                "components" to """[{"id":"root","component":"Text","text":"Corrected"}]"""),
        ) { error("Unexpected UI model request") }

        val documents = execution.send("show card", emptyList()).toList()
            .flatMap { it.functionResponses }.mapNotNull { it.a2uiDocument }
        assertEquals(1, documents.size)
        assertTrue(documents.single().immediate)
        assertTrue(documents.single().messages.last().contains("Corrected"))
    }

    @Test
    fun exhaustedCompositionRepairFallsBackOnceAndRejectsReusingTheToken() = runTest {
        var requests = 0
        val execution = execution(
            InMemorySessionService(),
            createArgs = mapOf("intent" to "create", "components" to "{}", "changes" to "image URL",
                "component_names" to listOf("Image")),
            repairArgs = mapOf("intent" to "create", "components" to "{}"),
            replayRepair = true,
        ) { requests++ }

        val completed = execution.send("show card", emptyList()).toList()
            .flatMap { it.functionResponses }.count { it.a2uiTask?.status == A2uiGenerationStatus.COMPLETED }
        assertEquals(1, requests)
        assertEquals(1, completed)
    }

    @Test
    fun parentAnswerPrecedesGenerationAndResultIsArchived() = runTest(timeout = 15.seconds) {
        val answerSeen = CompletableDeferred<Unit>()
        val sessions = InMemorySessionService()
        val execution = execution(sessions) { answerSeen.await() }
        val statuses = mutableListOf<A2uiGenerationStatus>()
        execution.send("show image", emptyList()).collect { event ->
            if (event.parts.any { it.text == "parent answer" }) answerSeen.complete(Unit)
            event.functionResponses.forEach { response ->
                response.a2uiTask?.let { statuses += it.status }
                if (response.a2uiDocument != null) assertTrue(answerSeen.isCompleted)
            }
        }
        assertEquals(listOf(A2uiGenerationStatus.PENDING, A2uiGenerationStatus.COMPLETED), statuses)
        assertNotNull(A2uiToolResult.extract(A2uiToolResult.TOOL_NAME, archivedResult(sessions)))
    }

    @Test
    fun previewReachesChatBeforeFinalSnapshotAndOnlyFinalIsArchived() = runTest(timeout = 15.seconds) {
        val sessions = InMemorySessionService()
        val previewSeen = CompletableDeferred<Unit>()
        val execution = execution(sessions, afterPreview = { previewSeen.await() }) {}
        val statuses = mutableListOf<A2uiGenerationStatus>()

        execution.send("show image", emptyList()).collect { event ->
            event.functionResponses.forEach { response ->
                val task = response.a2uiTask ?: return@forEach
                statuses += task.status
                if (task.status == A2uiGenerationStatus.PENDING && response.a2uiDocument != null) {
                    assertTrue(response.a2uiDocument!!.messages.last().contains("Preview"))
                    assertFalse(sessions.getSession(key)!!.events.any { it.author == A2uiGenerationTaskCodec.AUTHOR })
                    previewSeen.complete(Unit)
                }
            }
        }

        assertTrue(previewSeen.isCompleted)
        assertEquals(listOf(A2uiGenerationStatus.PENDING, A2uiGenerationStatus.PENDING, A2uiGenerationStatus.COMPLETED), statuses)
        assertTrue(A2uiToolResult.extract(A2uiToolResult.TOOL_NAME, archivedResult(sessions))!!
            .messages.last().contains("fixture.invalid"))
    }

    @Test
    fun completedCardReachesChatWhileParentIsStillGenerating() = runTest(timeout = 15.seconds) {
        val sessions = InMemorySessionService()
        val terminalSeen = CompletableDeferred<Unit>()
        val execution = execution(sessions, beforeParentAnswer = { terminalSeen.await() }) {}
        val statuses = mutableListOf<A2uiGenerationStatus>()

        execution.send("show image", emptyList()).collect { event ->
            if (event.parts.any { it.text == "parent answer" }) assertTrue(terminalSeen.isCompleted)
            event.functionResponses.forEach { response ->
                val task = response.a2uiTask ?: return@forEach
                statuses += task.status
                if (task.status == A2uiGenerationStatus.COMPLETED) {
                    assertNotNull(response.a2uiDocument)
                    assertFalse(sessions.getSession(key)!!.events.any { it.author == A2uiGenerationTaskCodec.AUTHOR })
                    terminalSeen.complete(Unit)
                }
            }
        }

        assertEquals(listOf(A2uiGenerationStatus.PENDING, A2uiGenerationStatus.COMPLETED), statuses)
        assertEquals(A2uiGenerationStatus.COMPLETED, A2uiGenerationTaskCodec.extract(archivedResult(sessions))!!.status)
    }

    @Test
    fun stalledGenerationTurnsIntoRetryableFailure() = runTest {
        val creates = A2uiCreateScope(this)
        val task = A2uiGenerationTask("call", "surface", "invocation", "image URL", setOf("Image"))
        creates.submit(task) { awaitCancellation() }
        creates.markPendingSent(task.surfaceId)
        val result = creates.snapshot().single().result.await()
        assertEquals(A2uiGenerationStatus.FAILED, A2uiGenerationTaskCodec.extract(result)!!.status)
        assertEquals(45_000L, testScheduler.currentTime)
    }

    @Test
    fun generationCanFinishBeforeThePendingResponseIsDelivered() = runTest {
        val published = CompletableDeferred<Map<String, Any>>()
        val creates = A2uiCreateScope(this) { published.complete(it) }
        val task = A2uiGenerationTask("call", "surface", "invocation", "image URL", setOf("Image"))
        val preview = A2uiDocument(task.surfaceId, listOf("fixture"))
        creates.submit(task) { publish ->
            publish(preview)
            emptyMap()
        }
        val result = creates.snapshot().single().result.await()
        assertEquals(A2uiGenerationStatus.COMPLETED, A2uiGenerationTaskCodec.extract(result)!!.status)
        assertFalse(published.isCompleted)
        creates.markPendingSent(task.surfaceId)
        assertEquals(preview, A2uiToolResult.extract(A2uiToolResult.TOOL_NAME, published.await()))
    }

    @Test
    fun stoppingAfterParentAnswerCancelsWorkerAndArchivesCancellation() = runTest(timeout = 15.seconds) {
        val sessions = InMemorySessionService()
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val execution = execution(sessions) {
            started.complete(Unit)
            try { awaitCancellation() } finally { stopped.complete(Unit) }
        }
        val job = launch {
            execution.send("show image", emptyList()).collect { event ->
                if (event.parts.any { it.text == "parent answer" }) {
                    started.await()
                    throw CancellationException("user stopped")
                }
            }
        }
        job.join()
        assertTrue(stopped.isCompleted)
        assertEquals(A2uiGenerationStatus.CANCELLED, A2uiGenerationTaskCodec.extract(archivedResult(sessions))!!.status)
    }

    @Test
    fun networkFailureDoesNotFailParentOrRetryPaidGeneration() = runTest(timeout = 15.seconds) {
        var calls = 0
        val sessions = InMemorySessionService()
        val execution = execution(sessions) { calls++; error("network") }
        val events = execution.send("show image", emptyList()).toList()
        assertTrue(events.flatMap { it.parts }.any { it.text == "parent answer" })
        assertEquals(A2uiGenerationStatus.FAILED, events.flatMap { it.functionResponses }.last().a2uiTask!!.status)
        assertEquals(1, calls)
    }

    @Test
    fun sameTurnDeleteWaitsForCreationAndCannotBeUndoneByLateDelivery() = runTest(timeout = 15.seconds) {
        val sessions = InMemorySessionService()
        val execution = execution(sessions, mutation = "delete") {}

        val events = execution.send("show then delete", emptyList()).toList()

        val documents = events.flatMap { it.functionResponses }.mapNotNull { it.a2uiDocument }
        assertTrue(documents.isNotEmpty())
        assertTrue(documents.last().deleted)
        assertTrue(A2uiToolResult.extract(A2uiToolResult.TOOL_NAME, archivedResult(sessions))!!.deleted)
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun archivedResult(sessions: InMemorySessionService): Map<String, Any?> {
        val event = sessions.getSession(key)!!.events.last { it.author == A2uiGenerationTaskCodec.AUTHOR }
        assertEquals(Role.SYSTEM, event.content!!.role)
        assertTrue(event.functionResponses().isEmpty())
        return event.customMetadata!![A2uiGenerationTaskCodec.RESULT_KEY] as Map<String, Any?>
    }

    private suspend fun execution(
        sessions: InMemorySessionService,
        mutation: String? = null,
        afterPreview: (suspend () -> Unit)? = null,
        beforeParentAnswer: suspend () -> Unit = {},
        createArgs: Map<String, Any?> = mapOf("intent" to "create", "changes" to "image URL", "component_names" to listOf("Image")),
        repairArgs: Map<String, Any?>? = null,
        replayRepair: Boolean = false,
        before: suspend () -> Unit,
    ): github.ponyhuang.gimi.domain.conversation.repository.ChatAgentExecution {
        var calls = 0
        val worker = object : Model {
            override val name = "worker"
            override fun generateContent(request: LlmRequest, stream: Boolean) = flow {
                before()
                assertTrue(stream)
                val preview = """{"final":false,"components":[{"id":"root","component":"Text","text":"Preview"}],"data":{}}""" + "\n"
                val final = """{"final":true,"components":[{"id":"root","component":"Image","url":"https://fixture.invalid/image.png"}],"data":{}}"""
                if (afterPreview != null) {
                    for (chunk in preview.chunked(preview.length / 2)) {
                        emit(LlmResponse(content = Content.fromText(Role.MODEL, chunk), partial = true))
                    }
                    afterPreview()
                }
                if (afterPreview != null) {
                    emit(LlmResponse(content = Content.fromText(Role.MODEL, final + "\n"), partial = true))
                    awaitCancellation()
                }
                emit(LlmResponse(content = Content.fromText(Role.MODEL, final), partial = true))
                val aggregate = if (afterPreview != null) preview + final else final
                emit(LlmResponse(content = Content.fromText(Role.MODEL, aggregate), partial = false))
            }
        }
        val parent = object : Model {
            override val name = "parent"
            override fun generateContent(request: LlmRequest, stream: Boolean) = flow {
                val step = calls++
                val parts = if (step == 0) listOf(
                    Part(functionCall = FunctionCall(id = "create", name = "generate_a2ui", args = createArgs)),
                ) else if (repairArgs != null && (step == 1 || step == 2 && replayRepair)) {
                    val token = request.contents.flatMap { it.parts }.mapNotNull { it.functionResponse }
                        .map { (it.response["result"] as? Map<*, *>) ?: it.response }
                        .firstNotNullOf { it["repair_id"] as? String }
                    listOf(Part(functionCall = FunctionCall(id = "repair-$step", name = "generate_a2ui",
                        args = repairArgs + ("repair_id" to token))))
                } else if (step == 1 && mutation != null) {
                    val response = request.contents.flatMap { it.parts }.mapNotNull { it.functionResponse }.last().response
                    val payload = (response["result"] as? Map<*, *>) ?: response
                    listOf(Part(functionCall = FunctionCall(id = "mutate", name = "generate_a2ui", args = mapOf(
                        "intent" to mutation, "target_surface_id" to payload["surfaceId"],
                    ))))
                } else {
                    beforeParentAnswer()
                    listOf(Part(text = "parent answer"))
                }
                emit(LlmResponse(content = Content(role = Role.MODEL, parts = parts)))
            }
        }
        val config = ModelConfig("service", null, ApiProtocol.OpenaiChatcompletions, "fixture", "fixture-key", "https://fixture.invalid")
        val access = object : ToolAccessRepository {
            override val defaultToolAccessMode = MutableStateFlow(ToolAccessMode.ALWAYS_AVAILABLE)
            override fun setDefaultToolAccessMode(mode: ToolAccessMode) { defaultToolAccessMode.value = mode }
        }
        val runner = AgentChatRunner(factory = {
            AgentRuntime(LlmAgent(name = "Assistant", model = parent,
                tools = listOf(GenerateA2uiTool(A2uiGeneration(worker, protocol), protocol))), config.toRuntimeMetadata())
        }, sessionService = sessions, artifactService = null, memoryService = null, toolAccessRepository = access)
        sessions.createSession(key)
        return AdkChatAgentRepository(runner).createExecution("chat", ModelSelection("service", "group", "fixture"),
            a2uiCapabilities = A2uiCapabilities("catalog",
                """{"components":{"Column":{},"Text":{},"Button":{},"Image":{},"MediaVolumeSlider":{},"FlashlightSwitch":{},"VoiceCloneCard":{}}}"""))
    }
}
