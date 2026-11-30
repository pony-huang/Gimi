English · [简体中文](../../zh/plugin/maps.md)

# Maps plugin

Audience: developers changing map providers or the plugin MCP contract.

Baidu Maps, Amap, and Tencent Maps each have one configuration. The settings page gives each provider its own card with its key, switch, official setup guide, and connection test. A single enabled provider is enough to use the plugin. Providers start disabled, can be enabled together, and become available to the agent on the next turn after saving. A connection test uses the current key, completes MCP initialization and tool discovery, and reports the tool count. Testing a draft leaves the active configuration unchanged. Individual map calls remain subject to provider permissions and quotas.

| Provider | Streamable HTTP endpoint | Credential |
|---|---|---|
| [Baidu Maps](https://lbs.baidu.com/docs/ai?title=mcpserver/quickstart) | `https://mcp.map.baidu.com/mcp` | Server-side AK in `ak` |
| [Amap](https://lbs.amap.com/api/mcp-server/gettingstarted) | `https://mcp.amap.com/mcp` | Key in `key` |
| [Tencent Maps](https://lbs.qq.com/service/MCPServer/MCPServerGuide/userGuide) | `https://mcp.map.qq.com/mcp` | WebService API Key in `key`, with `format=0` |

The APK declares connections from its saved configuration and uses the existing encrypted plugin configuration store. The agent sees provider-specific tool names in both resident and on-demand mode. MCP calls use the original tool names. See [Host ownership of plugin MCP](../adr/0001-host-owned-plugin-mcp.md).
