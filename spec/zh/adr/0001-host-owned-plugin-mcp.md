[English](../../en/adr/0001-host-owned-plugin-mcp.md) · 简体中文

# 宿主管理插件 MCP

读者：修改插件 ABI 或 MCP 运行时的开发者。

独立安装的插件可通过 `PluginMcpProvider` 声明 Streamable HTTP 端点。Gimi 宿主负责连接测试、工具发现和运行时会话，各插件共用 MCP 实现及凭据处理机制。独立接口保留现有 `AgentPlugin` 的 ABI。
