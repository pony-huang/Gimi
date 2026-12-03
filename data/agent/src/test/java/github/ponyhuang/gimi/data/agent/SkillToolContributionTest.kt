package github.ponyhuang.gimi.data.agent

import com.google.adk.kt.skills.SkillSource
import github.ponyhuang.gimi.data.agent.contribution.SkillToolContribution
import github.ponyhuang.gimi.domain.conversation.model.ToolAccessMode
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryStorage
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SkillToolContributionTest {
    @Test
    fun cachedToolsetRechecksLocalEnvironmentInBothAccessModes() = runTest {
        val library = mockk<SkillLibraryStorage>()
        val installer = github.ponyhuang.gimi.data.agent.tools.skills.InstallSkillTool(mockk())
        val contribution = SkillToolContribution(mockk<SkillSource>(), installer, library)
        val expected = setOf("list_skills", "load_skill", "load_skill_resource", "install_skill")
        for (mode in ToolAccessMode.entries) {
            val spec = AgentBuildSpec(toolAccessMode = mode, pluginRuntime = mockk())
            val tools = contribution.toolsets(spec).single()
            coEvery { library.isAvailable() } returns true
            assertEquals(expected, tools.getTools(null).map { it.name }.toSet())
            coEvery { library.isAvailable() } returns false
            assertEquals(emptyList<String>(), tools.getTools(null).map { it.name })
        }
    }
}
