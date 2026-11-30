package github.ponyhuang.gimi.pluginapi

/**
 * 可选的远端 MCP 插件能力。插件提供连接信息，宿主拥有测试、工具发现及会话生命周期。
 * 独立接口让先前编译的 [AgentPlugin] 仍可按原契约加载。
 */
interface PluginMcpProvider : AgentPlugin {
    /** 与配置页动作对应的连接测试标识。 */
    val mcpTestActionIds: Set<String>

    /** 根据已保存配置返回启用的连接。每个 ID 在此插件内必须稳定且唯一。 */
    fun activeMcpEndpoints(): List<PluginMcpEndpoint>

    /** 用当前表单草稿生成待测试的连接，缺少必需凭据时返回 null。 */
    fun mcpTestEndpoint(actionId: String, draft: Map<String, String>): PluginMcpEndpoint?
}

/**
 * 一个 Streamable HTTP MCP 连接。地址可能携带密钥，且不得写入日志或展示给用户。
 */
class PluginMcpEndpoint(
    val id: String,
    val displayName: String,
    val url: String,
)
