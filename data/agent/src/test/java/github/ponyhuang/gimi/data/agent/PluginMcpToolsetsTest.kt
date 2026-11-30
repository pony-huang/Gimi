package github.ponyhuang.gimi.data.agent

import com.google.adk.kt.tools.BaseTool
import com.google.adk.kt.tools.ToolContext
import com.google.adk.kt.tools.Toolset
import github.ponyhuang.gimi.domain.plugin.runtime.PluginRuntimeSnapshot
import github.ponyhuang.gimi.pluginapi.PluginConfig
import github.ponyhuang.gimi.pluginapi.PluginMcpEndpoint
import github.ponyhuang.gimi.pluginapi.PluginMcpProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PluginMcpToolsetsTest {

    @Test
    fun providersKeepDistinctToolNamesAndReuseUnchangedConnection() = runTest {
        val closed = mutableListOf<String>()
        val toolsets = PluginMcpToolsets { endpoint ->
            object : Toolset {
                override suspend fun getTools(readonlyContext: com.google.adk.kt.agents.ReadonlyContext?) =
                    listOf(object : BaseTool("geocoder", "Find an address") {
                        override fun declaration() = null
                        override suspend fun run(context: ToolContext, args: Map<String, Any?>) = "result"
                    })

                override fun close() { closed += endpoint.id }
            }
        }
        val plugin = object : PluginMcpProvider {
            override val pluginId = "maps"
            override val version = 1
            override val config = PluginConfig()
            override val mcpTestActionIds = emptySet<String>()
            var endpoints = listOf(
                PluginMcpEndpoint("baidu", "Baidu", "https://baidu.example/mcp"),
                PluginMcpEndpoint("tencent", "Tencent", "https://tencent.example/mcp"),
            )
            override fun activeMcpEndpoints() = endpoints
            override fun mcpTestEndpoint(actionId: String, draft: Map<String, String>) = null
        }

        val first = toolsets.resolve(PluginRuntimeSnapshot(1L, listOf(plugin)))
        assertEquals(
            listOf("maps_baidu_geocoder", "maps_tencent_geocoder"),
            first.flatMap { it.toolset.getTools() }.map { it.name },
        )

        plugin.endpoints = plugin.endpoints.drop(1)
        val second = toolsets.resolve(PluginRuntimeSnapshot(2L, listOf(plugin)))
        assertSame(first.last().toolset, second.single().toolset)
        assertEquals(listOf("baidu"), closed)
    }
}
