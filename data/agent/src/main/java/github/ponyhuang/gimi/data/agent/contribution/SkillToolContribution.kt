package github.ponyhuang.gimi.data.agent.contribution

import com.google.adk.kt.agents.ReadonlyContext
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.skills.SkillSource
import com.google.adk.kt.tools.SkillToolset
import com.google.adk.kt.tools.ToolContext
import com.google.adk.kt.tools.Toolset
import github.ponyhuang.gimi.data.agent.AgentBuildSpec
import github.ponyhuang.gimi.data.agent.AgentContribution
import github.ponyhuang.gimi.data.agent.AgentToolCatalogContext
import github.ponyhuang.gimi.data.agent.AgentToolCatalogEntry
import github.ponyhuang.gimi.data.agent.tools.skills.InstallSkillTool
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryStorage
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 技能贡献方：把 [SkillSource] 暴露的技能目录包装为 ADK [SkillToolset] 直接声明，
 * 两种访问模式使用同一可用性开关。每次声明重新检查本地环境，避免缓存的 Agent 保留停用入口。
 */
@Singleton
class SkillToolContribution @Inject constructor(
    private val skillSource: SkillSource,
    private val installer: InstallSkillTool,
    private val library: SkillLibraryStorage,
) : AgentContribution {

    override val id: String = ID

    override fun revision(): Any? = null

    private val skills = SkillToolset(skillSource)
    private val gatedTools = object : Toolset {
        override suspend fun getTools(readonlyContext: ReadonlyContext?) =
            if (library.isAvailable()) skills.getTools(readonlyContext) + installer else emptyList()

        override suspend fun processLlmRequest(toolContext: ToolContext, llmRequest: LlmRequest): LlmRequest =
            if (library.isAvailable()) skills.processLlmRequest(toolContext, llmRequest) else llmRequest
    }

    override suspend fun toolCatalog(context: AgentToolCatalogContext) =
        if (library.isAvailable()) listOf(AgentToolCatalogEntry("skill:install", listOf(installer))) else emptyList()

    override fun toolsets(spec: AgentBuildSpec): List<Toolset> = listOf(gatedTools)

    private companion object {
        const val ID: String = "skill"
    }
}
