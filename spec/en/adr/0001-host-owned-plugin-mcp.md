English · [简体中文](../../zh/adr/0001-host-owned-plugin-mcp.md)

# Host ownership of plugin MCP

Audience: developers changing the plugin ABI or MCP runtime.

An installable plugin can declare Streamable HTTP endpoints through `PluginMcpProvider`. Gimi owns connection probing, tool discovery, and runtime sessions so plugins share the same MCP implementation and credential handling. The separate interface preserves the existing `AgentPlugin` ABI.
