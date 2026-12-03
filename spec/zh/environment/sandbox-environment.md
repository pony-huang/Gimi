# 沙盒环境

简体中文 · [English](../../en/environment/sandbox-environment.md)

读者：调整 E2B 托管执行、设置或 Agent 接入的 Agent 和开发者。

| 改动 | 先读 | 验证 |
|---|---|---|
| 启用、连接、凭据、变量或模板选择 | [SandboxConfiguration](../../../domain/sandbox/src/main/kotlin/github/ponyhuang/gimi/domain/sandbox/SandboxConfiguration.kt)、[SandboxSettingsViewModel](../../../feature/sandbox/src/main/java/github/ponyhuang/gimi/feature/sandbox/SandboxSettingsViewModel.kt)、[SecureSandboxSettingsRepository](../../../data/sandbox/src/main/java/github/ponyhuang/gimi/data/sandbox/SecureSandboxSettingsRepository.kt) | 领域校验、设置持久化和 ViewModel 测试 |
| 会话标识、过期、取消或运行期间修改设置 | [SessionSandboxExecutionRepository](../../../data/sandbox/src/main/java/github/ponyhuang/gimi/data/sandbox/SessionSandboxExecutionRepository.kt) | 使用替代网关的会话仓库测试 |
| 提供方路由、输出映射、预览 URL 或 Agent 工具 | [SdkSandboxGateway](../../../data/sandbox/src/main/java/github/ponyhuang/gimi/data/sandbox/SdkSandboxGateway.kt)、[SandboxToolContribution](../../../data/agent/src/main/java/github/ponyhuang/gimi/data/agent/contribution/SandboxToolContribution.kt)、[E2B SDK](../../../sdk/e2b/README.md) | 网关、Agent contribution 和工具结果测试 |

## 设置与归属

`:feature:sandbox` 负责设置草稿和模板选择器，`:domain:sandbox` 定义连接校验与操作契约，`:data:sandbox` 保存设置、适配 SDK 并管理会话状态，`:data:agent` 通过领域仓库暴露工具。

启用开关与连接草稿独立保存。就绪要求已启用且通过领域校验。提供方连通性、E2B 是否接受凭据以及账户限制由远端操作确认。管理 API URL 和可选执行代理各有用途，代理负责路由命令、文件和解释器操作。管理密钥用于已认证的管理请求，应避免进入模型响应和远端进程环境变量。设置通过安全仓库保存，Agent 用其 revision 失效旧缓存。

`sandbox` contribution 根据就绪状态决定常驻工具、按需检索与工具目录的可见性。执行仓库会再查启用状态和配置。本地 Skill 库可用时才暴露 Skill 压缩包导入工具。

## 底层实现

`Agent 工具 → 会话沙盒仓库 → E2B Kotlin SDK → 远端 shell、文件服务或解释器`

管理 API 使用模板、空闲超时和环境变量创建实例，返回沙盒 ID、路由域名和实例访问令牌。E2B 官方托管服务为每个沙盒启动一台 Firecracker 微型虚拟机，每台都有独立的 Linux 内核。虚拟化由托管服务负责，Gimi 通过 SDK 调用已配置的端点。 [E2BClient](../../../sdk/e2b/src/main/kotlin/dev/e2b/sdk/E2BClient.kt) · [E2B 隔离架构](https://e2b.dev/security)

实例创建后，SDK 将命令交给实例内的 `envd` 进程服务，并以流式方式接收输出和退出事件。文件读写使用实例文件接口，代码执行使用独立的解释器端点。可选的执行代理可以转发这三类请求。创建、续期和远端关闭走管理 API。 [Commands](../../../sdk/e2b/src/main/kotlin/dev/e2b/sdk/Commands.kt) · [Transport](../../../sdk/e2b/src/main/kotlin/dev/e2b/sdk/Transport.kt)

## 会话与失败语义

- 持久的用户和会话标识决定使用哪个实例。仓库在首次操作时创建实例，同一实例的操作串行执行。句柄登记在 App 进程内。
- 仓库在操作前后刷新空闲期限，执行期间通过心跳续期。后台命令可在工具调用结束后继续运行，仍受实例过期约束。
- 已知实例停止或过期后，仓库会创建替代实例并报告环境重置。调用方应将旧实例的文件与进程 ID 视为已失效。
- 关闭沙盒或更改活动连接会使受影响实例失效，取消其请求并尝试关闭远端实例。尽力清理后继续传播取消。执行期间配置变更可能留下部分副作用，调用方应避免自动重放。
- 区分操作传输失败、命令退出状态和解释器错误。转换仓库结果时保留部分输出及重置信息。返回的预览 URL 表示访问路由，是否就绪取决于进程是否在该路由提供服务。

按[验证矩阵](../testing/testing.md#默认验证范围)和[付费集成规则](../testing/testing.md#http-与付费集成边界)选择检查。
