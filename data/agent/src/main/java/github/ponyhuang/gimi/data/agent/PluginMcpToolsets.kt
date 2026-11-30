package github.ponyhuang.gimi.data.agent

import com.google.adk.kt.agents.ReadonlyContext
import com.google.adk.kt.tools.BaseTool
import com.google.adk.kt.tools.ToolContext
import com.google.adk.kt.tools.Toolset
import github.ponyhuang.gimi.core.common.concurrent.cancellationAwareRunCatching
import github.ponyhuang.gimi.domain.mcp.model.McpServer
import github.ponyhuang.gimi.domain.plugin.runtime.PluginRuntimeSnapshot
import github.ponyhuang.gimi.pluginapi.AgentPlugin
import github.ponyhuang.gimi.pluginapi.PluginMcpEndpoint
import github.ponyhuang.gimi.pluginapi.PluginMcpProvider
import java.security.MessageDigest

/** 按插件修订同步连接，保留其余服务商已建立的会话。 */
internal class PluginMcpToolsets(
    private val createToolset: (PluginMcpEndpoint) -> Toolset = { endpoint ->
        McpServer(endpointUrl = endpoint.url).toOfficialMcpConfig().copy(useMcpResources = false).toToolset()
    },
) {
    private var revision = -1L
    private var entries = emptyMap<String, Entry>()

    @Synchronized
    fun resolve(runtime: PluginRuntimeSnapshot<AgentPlugin>): List<McpToolsetHandle> {
        // 目录与聊天可以同时读取快照。已淘汰的快照不能重新启用已关闭的服务商。
        if (runtime.revision < revision) return emptyList()
        if (runtime.revision == revision) return entries.values.map(Entry::handle)
        val previousEntries = entries
        val next = buildMap<String, Entry> {
            for (plugin in runtime.enabledPlugins.filterIsInstance<PluginMcpProvider>()) {
                val endpoints = cancellationAwareRunCatching { plugin.activeMcpEndpoints() }.getOrDefault(emptyList())
                for (endpoint in endpoints) {
                    val id = "${plugin.pluginId}:${endpoint.id}"
                    if (id in this) continue
                    val previous = previousEntries[id]
                    if (previous?.endpoint?.url == endpoint.url && previous.endpoint.displayName == endpoint.displayName) {
                        put(id, previous)
                    } else {
                        cancellationAwareRunCatching {
                            val toolset = NamespacedPluginMcpToolset(
                                prefix = toolName("${plugin.pluginId}_${endpoint.id}", 36),
                                provider = endpoint.displayName,
                                delegate = createToolset(endpoint),
                            )
                            put(id, Entry(endpoint, McpToolsetHandle(id, endpoint.displayName, true, toolset)))
                        }
                    }
                }
            }
        }
        entries.forEach { (id, entry) ->
            if (next[id] !== entry) runCatching { entry.handle.toolset.close() }
        }
        entries = next
        revision = runtime.revision
        return next.values.map(Entry::handle)
    }

    private class Entry(val endpoint: PluginMcpEndpoint, val handle: McpToolsetHandle)
}

private class NamespacedPluginMcpToolset(
    private val prefix: String,
    private val provider: String,
    private val delegate: Toolset,
) : Toolset by delegate {
    override suspend fun getTools(readonlyContext: ReadonlyContext?): List<BaseTool> =
        delegate.getTools(readonlyContext).map { tool ->
            // 对模型声明带来源的唯一名称，实际调用仍保留服务器工具原名。
            val name = "${prefix}_${toolName(tool.name, 63 - prefix.length)}"
            val description = "[$provider] ${tool.description}"
            object : BaseTool(name, description, tool.isLongRunning, tool.customMetadata) {
                override fun declaration() = tool.declaration()?.copy(name = name, description = description)
                override suspend fun run(context: ToolContext, args: Map<String, Any?>): Any = tool.run(context, args)
            }
        }
}

private val modelToolName = Regex("[A-Za-z0-9_-]+")
private val unsupportedToolNameCharacter = Regex("[^A-Za-z0-9_-]")

/** 长名称或不受支持的字符用短哈希消歧，保持模型函数名在 64 字符以内。 */
private fun toolName(value: String, limit: Int): String {
    if (value.length <= limit && modelToolName.matches(value)) return value
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        .take(5).joinToString("") { "%02x".format(it) }
    return value.replace(unsupportedToolNameCharacter, "_").take(limit - digest.length - 1) + "_" + digest
}
