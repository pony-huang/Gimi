package github.ponyhuang.gimi.data.modelaccess

import com.google.adk.kt.tools.BaseTool
import github.ponyhuang.gimi.core.storage.StorageRegistry
import github.ponyhuang.gimi.core.storage.WorkspaceStorageIds
import github.ponyhuang.gimi.data.modelaccess.deepseek.tool.DeepSeekWebTool
import github.ponyhuang.gimi.data.modelaccess.deepseek.tool.DeepSeekWebToolApi
import github.ponyhuang.gimi.data.modelaccess.glm.tool.GlmReaderTool
import github.ponyhuang.gimi.data.modelaccess.glm.tool.GlmWebSearchTool
import github.ponyhuang.gimi.data.modelaccess.glm.tool.GlmWebToolApi
import github.ponyhuang.gimi.data.modelaccess.kimi.tool.KimiWebTool
import github.ponyhuang.gimi.data.modelaccess.kimi.tool.KimiWebToolApi
import github.ponyhuang.gimi.data.modelaccess.minimax.speech.MiniMaxEndpoints
import github.ponyhuang.gimi.data.modelaccess.minimax.speech.MinimaxPendingVoiceStore
import github.ponyhuang.gimi.data.modelaccess.minimax.tool.MinimaxImageGenerationApi
import github.ponyhuang.gimi.data.modelaccess.minimax.tool.MinimaxImageGenerationTool
import github.ponyhuang.gimi.data.modelaccess.minimax.tool.MinimaxVoiceCloningApi
import github.ponyhuang.gimi.data.modelaccess.minimax.tool.MinimaxVoiceCloningTool
import github.ponyhuang.gimi.data.modelaccess.qwen.tool.QwenVoiceCloningApi
import github.ponyhuang.gimi.data.modelaccess.qwen.tool.QwenVoiceCloningTool
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolIds
import github.ponyhuang.gimi.domain.modelcatalog.model.OfficialToolSpec
import github.ponyhuang.gimi.domain.modelcatalog.model.QwenVoiceCloning
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.OkHttpClient

/**
 * 厂商本地函数工具的装配点：把厂商 SDK 工具类（DeepSeek/GLM/Kimi/Minimax）的
 * 构造收敛在适配层。编排层只凭 [OfficialToolSpec] 与已解析的凭据索取工具实例，
 * 不再 import 任何具体厂商工具类。
 */
@Singleton
class VendorLocalToolBinder internal constructor(
    private val httpClient: OkHttpClient,
    private val workspaceRootProvider: () -> File?,
    private val minimaxPendingVoiceStore: MinimaxPendingVoiceStore?,
) {
    @Inject
    constructor(
        httpClient: OkHttpClient,
        storageRegistry: StorageRegistry,
        minimaxPendingVoiceStore: MinimaxPendingVoiceStore,
    ) : this(
        httpClient = httpClient,
        workspaceRootProvider = { storageRegistry.resolve(WorkspaceStorageIds.WORKSPACE, create = true) },
        minimaxPendingVoiceStore = minimaxPendingVoiceStore,
    )

    /** 测试便捷构造：无需注入存储或待激活音色仓库的旧单测沿用本入口。 */
    constructor(httpClient: OkHttpClient) : this(
        httpClient = httpClient,
        workspaceRootProvider = { null },
        minimaxPendingVoiceStore = null,
    )

    /**
     * 装配 [spec.toolId] 的厂商工具集。
     *
     * @return 该 toolId 的工具列表；toolId 不属于任何厂商适配器时为 null，
     *   由调用方决定如何报错（ADK 原生工具不经过本装配点）。
     */
    fun createTools(spec: OfficialToolSpec, apiKey: String, conversationEndpoint: String): List<BaseTool>? =
        when (spec.toolId) {
            OfficialToolIds.DEEPSEEK_WEB_SEARCH,
            OfficialToolIds.DEEPSEEK_WEB_FETCH,
            -> listOf(DeepSeekWebTool(spec.toolId, DeepSeekWebToolApi(apiKey, httpClient)))
            OfficialToolIds.MINIMAX_IMAGE_GENERATION -> {
                val api = MinimaxImageGenerationApi(apiKey, httpClient)
                listOf(
                    MinimaxImageGenerationTool.textToImage(api),
                    MinimaxImageGenerationTool.imageToImage(api),
                )
            }
            OfficialToolIds.MINIMAX_VOICE_CLONING -> {
                val api = MinimaxVoiceCloningApi(
                    apiKey = apiKey,
                    httpClient = httpClient,
                    v1BaseUrl = MiniMaxEndpoints.v1BaseFromConversationEndpoint(conversationEndpoint),
                    workspaceRoot = workspaceRootProvider(),
                    pendingVoiceStore = minimaxPendingVoiceStore,
                )
                listOf(
                    MinimaxVoiceCloningTool.cloneVoice(api),
                    MinimaxVoiceCloningTool.listVoices(api),
                )
            }
            OfficialToolIds.QWEN_VOICE_CLONING -> {
                if (QwenVoiceCloning.isPlatformEndpoint(conversationEndpoint)) {
                    QwenVoiceCloningTool.create(QwenVoiceCloningApi(httpClient, apiKey, workspaceRootProvider()))
                } else {
                    emptyList()
                }
            }
            OfficialToolIds.GLM_WEB_SEARCH -> {
                val api = GlmWebToolApi(apiKey, conversationEndpoint, httpClient)
                listOf(GlmWebSearchTool(api), GlmReaderTool(api))
            }
            OfficialToolIds.KIMI_WEB_TOOLS -> {
                val api = KimiWebToolApi(apiKey, httpClient)
                spec.staticFunctionIds.map { KimiWebTool(it, api) }
            }
            else -> null
        }
}
