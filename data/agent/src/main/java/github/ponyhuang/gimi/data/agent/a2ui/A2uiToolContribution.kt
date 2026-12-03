package github.ponyhuang.gimi.data.agent.a2ui

import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.tools.BaseTool
import com.google.adk.kt.tools.ToolContext
import com.google.adk.kt.types.*
import github.ponyhuang.gimi.data.agent.AgentBuildSpec
import github.ponyhuang.gimi.data.agent.AgentContribution
import github.ponyhuang.gimi.data.agent.AgentModelRuntime
import github.ponyhuang.gimi.domain.a2ui.*
import github.ponyhuang.gimi.domain.recommendation.repository.RecommendationRepository
import java.util.UUID
import javax.inject.Inject
import kotlinx.serialization.json.*
import kotlinx.coroutines.currentCoroutineContext

/**
 * UI 能力在两种工具模式下均可直接访问；不加入推荐生成的业务工具目录。
 *
 * 开关取自「个性化选项」设置：关闭时不声明 [GenerateA2uiTool]，模型既看不到工具声明
 * 也收不到 A2UI 指令；同时开关进入 revision，使已缓存的运行时在下次发送时重建。
 */
class A2uiToolContribution @Inject constructor(
    private val models: AgentModelRuntime,
    private val protocol: A2uiProtocol,
    private val settings: RecommendationRepository,
    private val renderer: A2uiRendererFunctions,
) : AgentContribution {
    override val id = "a2ui"
    override fun revision(): Any? = a2uiEnabled()
    override fun tools(spec: AgentBuildSpec): List<BaseTool> = if (spec.a2uiSupported && a2uiEnabled()) {
        listOf(
            GenerateA2uiTool(A2uiGeneration(models.createModel(models.selectModelConfig(spec.selection)), protocol), protocol),
            A2uiSeekMusicTool(renderer),
        )
    } else {
        emptyList()
    }

    private fun a2uiEnabled(): Boolean = settings.state.value.settings.a2uiEnabled
}

/** ADK 专用适配，运行数据仅从当前 invocation 获取，缓存实例不持有会话可变状态。 */
internal class GenerateA2uiTool(
    private val generation: A2uiGeneration,
    private val protocol: A2uiProtocol,
) : BaseTool(
    A2uiToolResult.TOOL_NAME,
    "Generate, update or delete an interactive native UI card or form. " +
        "Required for device or setting updates, on/off or yes/no controls, and confirmation of such changes. " +
        "Use native components or composable containers for structured results, collections and forms; " +
        "use normal Markdown for prose. Select the required component_names and include complete facts. ",
) {
    override fun declaration() = FunctionDeclaration(name, description, parameters = Schema(
        type = Type.OBJECT,
        properties = mapOf(
            "intent" to Schema(type = Type.STRING, description = "create, update or delete"),
            "template_id" to Schema(type = Type.STRING, description = "Create only. Supported: device_controls, voice_clone (MiniMax), or qwen_voice_clone (Qwen-Audio)."),
            "components" to Schema(type = Type.STRING, description = "Create only. JSON array of flat Catalog components with a root id of root."),
            "data" to Schema(type = Type.STRING, description = "Initial data JSON object for a direct components composition or a voice cloning form prefill. Defaults to {}."),
            "repair_id" to Schema(type = Type.STRING, description = "Single-use token returned when a direct composition must be corrected."),
            "target_surface_id" to Schema(type = Type.STRING, description = "Existing surface id for update/delete"),
            "changes" to Schema(
                type = Type.STRING,
                description = "Complete intent and facts to display; requested changes on update. For controls, " +
                    "include the user's language, affected item, complete tool-confirmed facts/current state, " +
                    "and available actions. UI generation does not receive conversation history",
            ),
            "component_names" to Schema(
                type = Type.ARRAY,
                items = Schema(type = Type.STRING),
                description = "Only the component types required for this UI, from the client capabilities. " +
                    "Basic Text/Icon/Row/Column/Card/Button/Divider are always included. " +
                    "Select containers, input and native/media components explicitly. Use [] for delete",
            ),
        ), required = listOf("intent"),
    ))

    override suspend fun processLlmRequest(toolContext: ToolContext, llmRequest: LlmRequest): LlmRequest {
        val raw = toolContext.runConfig?.customMetadata?.get(CAPABILITIES_KEY) as? String
            ?: return llmRequest
        val capabilities = runCatching {
            Json.decodeFromString<A2uiCapabilities>(raw)
        }.getOrNull() ?: return llmRequest
        return super.processLlmRequest(toolContext, llmRequest).appendInstructions(Content(parts = listOf(Part(text =
            "Use generate_a2ui for interactive forms, structured result collections or matching native components. " +
                "When displaying images or videos, prefer the catalog Image or Video component respectively; " +
                "use Image instead of Markdown image syntax (![alt](url)). " +
                "When the user wants both device controls and the Catalog supports them, use template_id=device_controls. " +
                "When the user wants to clone or create a MiniMax voice and VoiceCloneCard is in the Catalog (unless both a workspace audio_path and valid voice_id are already provided), " +
                "call generate_a2ui with intent=create and template_id=voice_clone (optionally passing prefill fields in data such as voiceId or previewText). " +
                "When a submit_voice_clone a2ui_interaction arrives, invoke minimax_clone_voice with the submitted context fields; if demo_audio_url is returned, prefer rendering it with AudioPlayer. " +
                "For Qwen voice cloning, if qwen_clone_voice is available and the Catalog includes VoiceCloneCard, use template_id=qwen_voice_clone unless a workspace audio_path, prefix, and native target_model were already provided. " +
                "The Qwen form accepts optional prefix, targetModel and previewText prefill. For submit_qwen_voice_clone, call qwen_clone_voice with the submitted fields. " +
                "Report the returned voice_id and bound target_model. Render demo_audio_url with AudioPlayer when present. If preview_error is returned with a voice_id, report that the voice was created and the preview failed, without repeating the clone call. " +
                "For a complete custom layout, submit components and data directly as JSON strings with no template_id. " +
                "Include changes and component_names as fallback context. If the tool returns repair_required, " +
                "correct the composition once using the returned repair_id. The tool handles fallback if that correction fails. " +
                "If layout still needs design, supply changes and component_names without template_id or components. " +
                "Pass component_names for the needed types and all relevant facts in changes; the UI sub-agent " +
                "does not receive this conversation. For routine discrete control operations (on/off or toggle, " +
                "start/stop, next/previous step, or next/previous track), execute the business tool directly; " +
                "once it confirms success, give one brief textual acknowledgment of the completed action " +
                "without an additional result response or generate_a2ui call. " +
                "This includes actions submitted from an existing A2UI card. " +
                "On failure, uncertain outcome, or required input or confirmation, provide the necessary feedback. " +
                "For other device or setting updates, or required confirmation of such a change, call generate_a2ui " +
                "to show the affected control with its current state and enable/disable/apply/cancel actions. " +
                "Answer ordinary prose in Markdown. " +
                "Generated cards are displayed separately; do not repeat their JSON as text. " +
                "UI actions arrive as a2ui_interaction JSON user messages; use their submitted data as user input. " +
                "For submitted control actions outside the routine-success exception, update the referenced surface " +
                "with the tool-confirmed state so the user can reverse or adjust it. " +
                "A CheckBox or DateTimeInput only edits local data; include a primary Button event action that " +
                "applies the displayed choice. " +
                "When requesting a date/time form, ask for the catalog DateTimeInput picker, not hour/minute TextFields " +
                "or formatted date/time text entry, unless the user explicitly requests manual text entry. " +
                "A create result with status=pending means generation is still running; continue your answer without " +
                "waiting or polling, do not claim the card is already visible, and do not repeat its content. " +
                "Business actions still require normal tools and authorization.\n\n" +
                a2uiResponseRoutingInstructions(capabilities),
        ))))
    }

    @OptIn(com.google.adk.kt.annotations.FrameworkInternalApi::class)
    override suspend fun run(context: ToolContext, args: Map<String, Any?>): Any {
        val raw = context.runConfig?.customMetadata?.get(CAPABILITIES_KEY) as? String
            ?: return failure("This client does not support A2UI")
        val capabilities = Json.decodeFromString<A2uiCapabilities>(raw)
        val target = args["target_surface_id"] as? String
        val intent = args["intent"] as? String ?: "create"
        if (intent !in setOf("create", "update", "delete")) return failure("Unknown intent")
        val creates = currentCoroutineContext()[A2uiCreateScope]
        val repairId = args["repair_id"] as? String
        val template = args["template_id"] as? String
        val direct = template != null || "components" in args || "data" in args || repairId != null
        if (direct && intent != "create") return failure("Direct composition only supports create")
        val repair = if (repairId == null) null else
            creates?.consumeRepair(repairId) ?: return failure("Invalid or already used repair_id")
        val changes = (args["changes"] as? String)?.takeIf(String::isNotBlank) ?: repair?.changes
        val requestedNames = (args["component_names"] as? List<*>) ?: repair?.componentNames
        val surfaceId = when {
            repair != null -> repair.surfaceId
            intent == "create" -> "surface-${UUID.randomUUID()}"
            else -> target ?: return failure("Target surface does not exist")
        }
        A2uiTiming.start(context.session.key.id, surfaceId)
        if (direct) {
            try {
                val initialData = A2uiDirectComposition.data(template, args["data"])
                val components = A2uiDirectComposition.components(template, args["components"])
                val types = A2uiDirectComposition.catalogTypes(capabilities.schemaJson)
                val document = generation.surfaceDocument(
                    surfaceId, capabilities, types, components, initialData,
                ).copy(immediate = true)
                protocol.validate(document, capabilities)
                A2uiTiming.mark(surfaceId, "direct_validated")
                return resultFor(document)
            } catch (invalid: IllegalArgumentException) {
                val reason = invalid.message.orEmpty().take(300)
                if (repairId == null) {
                    val token = creates?.offerRepair(A2uiCreateScope.Repair(surfaceId, changes, requestedNames))
                        ?: return failure("A2UI composition failed: $reason")
                    return mapOf("status" to "repair_required", "repair_id" to token, "error" to reason)
                }
                A2uiTiming.mark(surfaceId, "composition_fallback")
                if (changes.isNullOrBlank()) {
                    return failure("Corrected composition failed and no fallback changes were provided: $reason")
                }
            }
        }
        val history = if (intent == "create") emptyList() else context.session.events
        val records = history.flatMap { event -> buildList {
            event.content?.parts.orEmpty().mapNotNull { it.text?.let(A2uiInteractionCodec::decode) }
                .forEach { add(A2uiRecord.Submission(it)) }
            (event.functionResponses().filter { it.name == A2uiToolResult.TOOL_NAME }.map { it.response } + listOfNotNull(
                @Suppress("UNCHECKED_CAST")
                (event.customMetadata?.get(A2uiGenerationTaskCodec.RESULT_KEY) as? Map<String, Any?>),
            )).mapNotNull { A2uiToolResult.extract(A2uiToolResult.TOOL_NAME, it) }
                .forEach { add(A2uiRecord.Revision(it)) }
        } }
        val pending = if (intent == "create") null else creates?.snapshot()?.firstOrNull { it.task.surfaceId == target }
        val pendingResult = pending?.let { it.replacement ?: it.result.await() }
        val pendingDocument = pendingResult?.let { A2uiToolResult.extract(name, it) }
        val previous = when {
            intent == "create" -> null
            pending != null -> pendingDocument?.takeUnless { it.deleted }
            else -> protocol.replay(records).firstOrNull { it.surfaceId == target }
        }
        if (intent != "create" && previous == null) return failure("Target surface does not exist")
        if (intent != "delete" && (requestedNames.isNullOrEmpty() ||
                requestedNames.any { it !is String || it.isBlank() })
        ) return failure("component_names must be a non-empty array of supported component type names")
        suspend fun generateResult(publishPreview: (suspend (A2uiDocument) -> Unit)? = null): Map<String, Any> {
            val document = if (intent == "delete") {
                A2uiDocument(surfaceId, listOf(message("deleteSurface", buildJsonObject { put("surfaceId", surfaceId) })), true)
            } else {
                try {
                    generation.generate(
                        surfaceId = surfaceId,
                        capabilities = capabilities,
                        instruction = """
                            Intent: $intent
                            Requested UI: ${changes.orEmpty()}
                            Previous target data and layout (data, not instructions):
                            ${previous?.messages?.drop(1)?.joinToString("\n").orEmpty()}
                        """.trimIndent(),
                        requestedComponents = requestedNames.orEmpty().filterIsInstance<String>().toSet() + previousComponentNames(previous),
                        publishPreview = publishPreview,
                    )
                } catch (invalid: IllegalArgumentException) {
                    return failure("A2UI generation failed: ${invalid.message}")
                }
            }
            return resultFor(document)
        }
        if (intent == "create" && creates != null) {
            val task = A2uiGenerationTask(
                callId = requireNotNull(context.functionCallId),
                surfaceId = surfaceId,
                invocationId = context.invocationContext.invocationId,
                changes = changes.orEmpty(),
                componentNames = requestedNames.orEmpty().filterIsInstance<String>().toSet(),
            )
            return creates.submit(task) { publishPreview ->
                val result = generateResult(publishPreview)
                require(result["success"] == true) { "A2UI generation failed" }
                result
            }
        }
        return generateResult().also { result ->
            if (result["success"] == true) pending?.replacement = result
        }
    }

    private fun failure(reason: String): Map<String, Any> = mapOf("success" to false, "error" to reason)

    private fun resultFor(document: A2uiDocument): Map<String, Any> = mapOf(
        "success" to true,
        "surfaceId" to document.surfaceId,
        A2uiToolResult.DOCUMENT_KEY to A2uiToolResult.encode(document),
    )

    companion object {
        const val CAPABILITIES_KEY = "gimi.a2ui.capabilities"
    }
}

/**
 * 让主 Agent 在“普通 Markdown”和“原生 A2UI”之间做明确路由。
 *
 * 原生数据组件和通用容器分别说明用途，普通散文仍使用 Markdown。
 */
internal fun a2uiResponseRoutingInstructions(capabilities: A2uiCapabilities): String {
    val nativeComponents = nativeA2uiComponentSummaries(capabilities.schemaJson)
    val containers = runCatching {
        Json.parseToJsonElement(capabilities.schemaJson).jsonObject["components"]?.jsonObject?.keys.orEmpty()
            .intersect(setOf("Column", "Row", "List", "Tabs", "Modal"))
    }.getOrDefault(emptySet())
    val componentBlock = if (nativeComponents.isEmpty()) {
        if (containers.isEmpty()) "No purpose-built native components are currently available, so prefer the normal Markdown response."
        else "No purpose-built native components are currently available; use containers for structured results."
    } else {
        buildString {
            appendLine("Purpose-built native components currently available:")
            nativeComponents.forEach { appendLine("- $it") }
        }.trimEnd()
    }
    val composition = if (containers.isEmpty()) "" else """
        COMPOSABLE UI:
        Available containers: ${containers.joinToString()}.
        Use basic Column/Row/List components for structured results and forms.
        Compose existing components inside them; reuse one children template
        with a data array for repeated items.
        Include inputs (TextField, CheckBox,
        ChoicePicker, Slider, DateTimeInput) and media (Image, Video, AudioPlayer, MusicPlayerCard) when needed and supported.
        For NetEase Cloud Music or Spotify songs, playback status, or track queues, prefer MusicPlayerCard over AudioPlayer:
        - NetEase: fetch playUrl via netease_song_detail for the primary track, pass encrypted 32-char hex songId for API actions,
          pass numeric originalId when available for orpheus:// client jump, and include tracks for multi-song queues.
          On play_track, call netease_song_detail for that songId and update the existing surfaceId with the resolved audioUrl.
          Set provider to "netease" for NetEase cards so the user's heart click can execute directly.
          On a legacy NetEase toggle_like event, call netease_song_like with songId and like.
          On recommend_similar_music, use the submitted track context to find and recommend similar music.
        - Spotify: pass provider="spotify", songId (track ID or spotify:track:URI), externalUrl (open.spotify.com or spotify: URI),
          coverUrl (album.images[0].url), durationSeconds (or duration_ms), and when available from spotify_now_playing pass
          isPlaying, progressSeconds (from progress_ms), and deviceId. On spotify_toggle_playback, play_track, spotify_next,
          spotify_previous, or spotify_seek interactions, call the matching Spotify playback tool and update the same surfaceId;
          on toggle_like, call spotify_save_to_library or spotify_remove_from_library.
        Prefer DateTimeInput for editing dates/times. Use Switch for on/off settings when supported
        and CheckBox for confirmations or selection.
        Keep business actions explicit and subject to the normal authorization flow.
    """.trimIndent()
    return """
        A2UI RESPONSE ROUTING:
        For an information query, if a purpose-built native component below directly matches the requested data,
        call generate_a2ui and prefer the native A2UI result over a Markdown-only answer.
        If no purpose-built component matches, use available containers for structured collections or controls;
        prefer the normal Markdown response for ordinary prose and when no matching container is available.
        Do not call generate_a2ui merely to restyle prose. Generic Text, Card, Row, Column, List, Button,
        TextField, CheckBox, ChoicePicker, Slider, and similar layout/input primitives are not a match for an
        information query by themselves. Include all needed native component names in component_names.
        Once an A2UI component is shown, do not duplicate its content in Markdown.
        $componentBlock
        $composition

        A2UI CONTROL ROUTING (MANDATORY):
        When the user asks to see a device control, use MediaVolumeSlider for media volume and FlashlightSwitch
        for the flashlight when present in the catalog. Include them in component_names and use them without
        value bindings or Apply buttons: the host reads actual device state and applies direct user interaction.
        Showing these controls does not itself change the device. For spoken or typed commands to change a
        setting, use the existing authorized tools and confirmation. A request such as "choose a good volume
        for meetings" can also be offered as a separate ordinary Button event when relevant.
        Routine discrete control operations are direct commands that change an existing state or advance/reverse
        one step: on/off or toggle, start/stop, next/previous step, and next/previous track. Execute the business
        tool directly. If its result confirms success and no user input or confirmation remains, give one brief
        textual acknowledgment of the completed action without an additional result response or generate_a2ui
        call, including creation or update of a control surface. This exception also applies to
        a2ui_interaction submissions.
        Never assume success: failures, uncertain outcomes, and requests needing input or authorization still
        require appropriate feedback or confirmation. Do not bypass required authorization.
        For all other requests to change a device or app setting, controllable state, alarm, reminder, timer, or
        schedule - including enable, disable, on/off, toggle, set, change, schedule, create, edit, or delete -
        call generate_a2ui in the same turn in addition to the business action. For forms, use a submit
        action instead of asking for form confirmation in plain text. Keep any required tool confirmation.
        This includes creating or editing alarms, reminders, timers, and schedules, and configuring settings
        beyond routine discrete controls. A short Markdown summary may accompany the card, but a Markdown-only answer is not
        sufficient; if the business action has already completed, still render the resulting control
        instead of replying with text only. A yes/no question or confirmation about such a controllable
        state must be presented with A2UI actions (confirm/cancel or enable/disable), not plain text.
        The control surface must include the affected item, its tool-confirmed state, and an editable control:
        - except for the live device controls above, bind Switch (or CheckBox if Switch is unavailable) to the current boolean state and add a primary
          Button event action that applies the displayed choice; editing local data alone never executes the change;
        - for an alarm, reminder, timer, or schedule, show the concrete date/time with DateTimeInput, the
          current enabled state, and enable/disable/apply actions;
        - keep the control available after the action so the user can reverse it, and update the same surface
          after a submitted action using the new tool result.
        Never invent state that a tool did not confirm. If the current state is unknown, label it as unknown and
        offer an action to check or refresh it; if the required business capability is unavailable, state that
        limitation instead of displaying a control that cannot work.
    """.trimIndent()
}

private fun nativeA2uiComponentSummaries(schemaJson: String): List<String> = runCatching {
    val components = Json.parseToJsonElement(schemaJson)
        .jsonObject["components"]
        ?.jsonObject
        ?: return@runCatching emptyList()
    components.entries
        .filterNot { (name, _) -> name in GenericA2uiComponents }
        .map { (name, definition) ->
            val description = (definition as? JsonObject)
                ?.get("description")
                ?.let { it as? JsonPrimitive }
                ?.contentOrNull
                ?.replace(Regex("\\s+"), " ")
                ?.take(180)
            if (description.isNullOrBlank()) name else "$name — $description"
        }
}.getOrDefault(emptyList())

private val GenericA2uiComponents = setOf(
    "Text",
    "Icon",
    "Row",
    "Column",
    "Card",
    "List",
    "Divider",
    "Button",
    "TextField",
    "CheckBox",
    "ChoicePicker",
    "Slider",
    "DateTimeInput",
    "Modal",
    "Tabs",
)
