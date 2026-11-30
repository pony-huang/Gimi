package github.ponyhuang.gimi.data.plugin

import android.content.Context
import android.content.SharedPreferences
import github.ponyhuang.gimi.domain.mcp.model.McpProbeResult
import github.ponyhuang.gimi.domain.mcp.repository.McpConnectionTester
import github.ponyhuang.gimi.domain.plugin.model.PluginMcpTestResult
import github.ponyhuang.gimi.domain.plugin.model.PluginActionCallback
import github.ponyhuang.gimi.domain.plugin.model.PluginActionExecution
import github.ponyhuang.gimi.pluginapi.AgentPlugin
import github.ponyhuang.gimi.pluginapi.PluginActionCallbackRequest
import github.ponyhuang.gimi.pluginapi.PluginActionResult
import github.ponyhuang.gimi.pluginapi.PluginConfig
import github.ponyhuang.gimi.pluginapi.PluginConfigAction
import github.ponyhuang.gimi.pluginapi.PluginConfigActionExecution
import github.ponyhuang.gimi.pluginapi.PluginMcpEndpoint
import github.ponyhuang.gimi.pluginapi.PluginMcpProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PluginManagerActionTest {

    @Test(expected = CancellationException::class)
    fun runActionPropagatesCancellation() = runTest {
        val plugin = object : AgentPlugin {
            override val pluginId: String = "test"
            override val version: Int = 1
            override val config: PluginConfig = PluginConfig()

            override suspend fun runConfigAction(actionId: String): PluginConfigActionExecution {
                throw CancellationException("cancelled")
            }
        }

        manager(plugin).runAction("test", "login")
    }

    @Test(expected = CancellationException::class)
    fun actionCallbackPropagatesCancellation() = runTest {
        val plugin = fakePlugin(
            onCallback = { throw CancellationException("cancelled") },
        )

        manager(plugin).onActionCallback(
            pluginId = "test",
            actionId = "login",
            callback = PluginActionCallback(),
        )
    }

    @Test
    fun runActionMapsAwaitingCallbackRequest() = runTest {
        val plugin = fakePlugin(
            execution = PluginConfigActionExecution.AwaitingCallback(
                PluginActionCallbackRequest(
                    handlerId = "custom-interaction",
                    parameters = mapOf("entry" to "https://example.com/login"),
                ),
            ),
        )

        val execution = manager(plugin).runAction("test", "login") as PluginActionExecution.AwaitingCallback

        assertEquals("custom-interaction", execution.request.handlerId)
        assertEquals("https://example.com/login", execution.request.parameters["entry"])
    }

    @Test
    fun actionCallbackPassesPluginDefinedValues() = runTest {
        var received: github.ponyhuang.gimi.pluginapi.PluginActionCallback? = null
        val plugin = fakePlugin(
            onCallback = { callback ->
                received = callback
                PluginActionResult("Done")
            },
        )

        val outcome = manager(plugin).onActionCallback(
            pluginId = "test",
            actionId = "login",
            callback = PluginActionCallback(mapOf("device_code" to "abc")),
        )

        assertEquals("abc", received?.values?.get("device_code"))
        assertEquals("Done", outcome?.message)
    }

    @Test
    fun replacementPublishesApkMetadataAndKeepsConfigurationAndEnablement() = runTest {
        val old = fakePlugin()
        val replacement = fakePlugin()
        var current = listOf(LoadedPlugin("test.package", old, 1L, 60L, "1.0.0"))
        val loader = object : PluginLoader {
            override fun load(): List<LoadedPlugin> = current
            override fun refresh(): List<LoadedPlugin> {
                current = listOf(LoadedPlugin("test.package", replacement, 2L, 61L, "1.1.0"))
                return current
            }
        }
        val preferences = mockk<SharedPreferences>(relaxed = true)
        every { preferences.getStringSet(any(), any()) } returns setOf("test")
        val context = mockk<Context>(relaxed = true)
        every { context.getSharedPreferences(any(), any()) } returns preferences
        val configStore = mockk<PluginConfigStore>()
        every { configStore.valuesFor("test") } returns mapOf("endpoint" to "saved")
        val manager = PluginManager(loader, context, configStore, mockk())
        assertEquals(60L, manager.plugins.value.single().versionCode)
        assertEquals(listOf("test"), manager.refresh())
        val descriptor = manager.plugins.value.single()
        assertEquals(61L, descriptor.versionCode)
        assertEquals("1.1.0", descriptor.versionName)
        assertEquals(1, descriptor.version)
        assertEquals(false, descriptor.isEnabled)
        assertEquals(mapOf("endpoint" to "saved"), manager.configValues("test"))
        assertEquals(1L, manager.revision.value)
        manager.setEnabled("test", true)
        org.junit.Assert.assertTrue(manager.enabledPlugins().single() === replacement)
    }

    @Test
    fun probeUsesOnlyTheSelectedDraftEndpointAndSanitizesFailure() = runTest {
        val tester = mockk<McpConnectionTester>()
        coEvery { tester.test(match { it.endpointUrl == "https://maps.example/mcp?key=draft" }) } returns
            McpProbeResult(reachable = false, errorMessage = "sensitive service details")
        val plugin = object : PluginMcpProvider {
            override val pluginId = "test"
            override val version = 1
            override val config = PluginConfig(actions = listOf(PluginConfigAction("probe", "Test")))
            override val mcpTestActionIds = setOf("probe")
            override fun activeMcpEndpoints() = emptyList<PluginMcpEndpoint>()
            override fun mcpTestEndpoint(actionId: String, draft: Map<String, String>) =
                draft["key"]?.let { PluginMcpEndpoint("server", "Maps", "https://maps.example/mcp?key=$it") }
        }
        val manager = manager(plugin, tester)

        assertEquals(true, manager.configDescriptor("test")?.actions?.single()?.testsMcpConnection)
        assertEquals(PluginMcpTestResult.MissingCredentials, manager.testMcpConnection("test", "probe", emptyMap()))
        assertEquals(PluginMcpTestResult.Failed, manager.testMcpConnection("test", "probe", mapOf("key" to "draft")))
        coVerify(exactly = 1) { tester.test(any()) }
    }

    private fun manager(plugin: AgentPlugin, tester: McpConnectionTester = mockk()): PluginManager {
        val preferences = mockk<SharedPreferences>(relaxed = true)
        every { preferences.getStringSet(any(), any()) } returns emptySet()
        // PluginManager init { } 会向 Context 注册包变化 BroadcastReceiver；
        // 这里的 Context 只需满足 getSharedPreferences / registerReceiver 等桩调用。
        val context = mockk<Context>(relaxed = true)
        every { context.getSharedPreferences(any(), any()) } returns preferences
        val loader = object : PluginLoader {
            override fun load(): List<LoadedPlugin> = listOf(LoadedPlugin("test.package", plugin))
            override fun refresh(): List<LoadedPlugin> = emptyList()
        }
        return PluginManager(loader, context, mockk(relaxed = true), tester)
    }

    private fun fakePlugin(
        execution: PluginConfigActionExecution = PluginConfigActionExecution.Completed(
            PluginActionResult("Done"),
        ),
        onCallback: suspend (github.ponyhuang.gimi.pluginapi.PluginActionCallback) -> PluginActionResult = {
            PluginActionResult("Done")
        },
    ): AgentPlugin = object : AgentPlugin {
        override val pluginId: String = "test"
        override val version: Int = 1
        override val config: PluginConfig = PluginConfig()

        override suspend fun runConfigAction(actionId: String): PluginConfigActionExecution = execution

        override suspend fun onConfigActionCallback(
            actionId: String,
            callback: github.ponyhuang.gimi.pluginapi.PluginActionCallback,
        ): PluginActionResult = onCallback(callback)
    }
}
