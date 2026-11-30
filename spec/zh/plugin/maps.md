[English](../../en/plugin/maps.md) · 简体中文

# 地图插件

读者：修改地图服务商接入或插件 MCP 契约的开发者。

百度地图、高德地图和腾讯地图各有一套配置。设置页为每家提供独立卡片，包含密钥、启用开关、官方接入文档和连接测试。配置并启用任意一家即可使用。各服务默认关闭，可同时启用，保存后从下一轮对话开始可用。连接测试使用当前输入的密钥，完成 MCP 初始化和工具发现，并显示工具数量。测试草稿不会修改生效配置。实际工具调用仍受服务商权限和配额限制。

| 服务商 | Streamable HTTP 端点 | 凭据 |
|---|---|---|
| [百度地图](https://lbs.baidu.com/docs/ai?title=mcpserver/quickstart) | `https://mcp.map.baidu.com/mcp` | 在 `ak` 中传递服务端 AK |
| [高德地图](https://lbs.amap.com/api/mcp-server/gettingstarted) | `https://mcp.amap.com/mcp` | 在 `key` 中传递 Key |
| [腾讯地图](https://lbs.qq.com/service/MCPServer/MCPServerGuide/userGuide) | `https://mcp.map.qq.com/mcp` | 在 `key` 中传递 WebService API Key，并设置 `format=0` |

独立 APK 根据已保存的配置声明连接，配置沿用现有插件加密存储。常驻和按需模式都向 Agent 声明带服务商标识的工具名。MCP 调用使用服务端原名。参见[宿主管理插件 MCP](../adr/0001-host-owned-plugin-mcp.md)。
