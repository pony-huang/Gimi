# 本地环境

简体中文 · [English](../../en/environment/local-environment.md)

读者：调整设备端 Debian 运行时、App 接入或 Agent 接入的 Agent 和开发者。

| 改动 | 先读 | 验证 |
|---|---|---|
| 伴生运行时可用性、安装、更新或恢复 | [EnvironmentRepository](../../../domain/environment/src/main/kotlin/github/ponyhuang/gimi/domain/environment/EnvironmentRepository.kt)、[PrepareRuntimeUpdateUseCase](../../../domain/environment/src/main/kotlin/github/ponyhuang/gimi/domain/environment/PrepareRuntimeUpdateUseCase.kt)、[EnvironmentViewModel](../../../feature/environment/src/main/java/github/ponyhuang/gimi/feature/environment/EnvironmentViewModel.kt)、[App 打包](../../../app/build.gradle.kts) | 运行状态与更新测试。改动打包或安装入口时，再构建 APK 并在设备上验证安装或更新流程。 |
| 命令、任务生命周期、输出、输入或终端 | [EnvironmentToolContribution](../../../data/agent/src/main/java/github/ponyhuang/gimi/data/agent/contribution/EnvironmentToolContribution.kt)、[CompanionEnvironmentRepository](../../../data/environment/src/main/java/github/ponyhuang/gimi/data/environment/CompanionEnvironmentRepository.kt)、[RuntimeEngine](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeEngine.kt) | Agent 与运行时任务测试。用托管任务设备测试验证真实进程与服务行为。 |
| 文档交换或 Skill 准备 | [EnvironmentFileBridge](../../../domain/environment/src/main/kotlin/github/ponyhuang/gimi/domain/environment/EnvironmentFileBridge.kt)、[CompanionFileBridge](../../../data/environment/src/main/java/github/ponyhuang/gimi/data/environment/CompanionFileBridge.kt)、[RuntimeFileExchange](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeFileExchange.kt)、[RuntimeSkillLibrary](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeSkillLibrary.kt) | 文件桥、文件交换和 Skill 测试。系统选择器契约变更时在设备上验证。 |

## 归属与可用性

- `:feature:environment` 负责设置界面，`:domain:environment` 定义状态与执行契约，`:data:environment` 负责 Android 客户端、文件和 Skill 适配器。
- `:environment-runtime` 负责 Debian 根文件系统、终端、恢复和托管进程。Gimi 将它作为 APK 资源随包分发，并单独安装。App 通过受签名权限保护的 Provider 调用。运行时拥有内部服务，并通过系统文档选择器授予访问权限。参见[运行时清单](../../../environment-runtime/src/main/AndroidManifest.xml)。
- 应用包是否存在、Provider 是否连通、根文件系统是否安装、Agent 是否启用、终端是否活跃和 API 兼容性是独立状态。Provider API 契约决定兼容性，APK 版本码决定是否提供随包更新。更新流程会重新检查状态，需要停止 Agent 执行、安装或活跃终端会话时，确认后才会停止并提供安装 APK。
- Agent 状态工具持续可用，便于诊断。`environment` contribution 在暴露工具时检查当前可用性，执行时再次检查状态。运行时实时状态排除在 Agent 缓存 revision 之外。

## 底层实现

`Agent 工具 → Android 客户端 → Binder → 伴生应用 Provider → PRoot → Debian shell`

随包 APK 提供运行器。初始化时，伴生应用下载 Debian 根文件系统压缩包，校验摘要后解包到应用私有存储。根文件系统提供 `/bin`、`/etc` 等用户空间程序和配置。 [RootfsInstaller](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RootfsInstaller.kt)

Android 客户端通过 Binder 调用受签名权限保护的 Provider。执行命令时，伴生应用启动 PRoot。PRoot 使用 Linux 的 `ptrace` 跟踪进程并转换文件路径。Debian 进程打开 `/etc/os-release` 时，看到的是伴生应用根文件系统下的对应文件。进程使用 Android 的 Linux 内核，PRoot 模拟的 root 身份仍受伴生应用的 Android UID 和 SELinux 权限约束。 [RuntimeProvider](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeProvider.kt) · [RuntimeEngine](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeEngine.kt) · [PRoot 官方文档](https://proot-me.github.io/)

伴生应用持有 shell 进程及其输入输出管道，分别读取 stdout 和 stderr，并将 stdin 放入队列，避免命令等待读取输入时阻塞 Binder 调用。调用方通过托管任务 ID 访问对应的进程状态。 [RuntimeEngine](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeEngine.kt) · [RuntimeJobInput](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeJobInput.kt)

从 Android 桌面打开 LinuxRuntime 可以安装共享的 Debian 文件系统。桌面入口使用 Termux 终端库为 Bash 创建一个 PTY 会话，主目录为 `/home/user`。伴生应用进程存活时，Activity 重建后可以继续原会话。Agent 开关控制托管执行及其自身提出的安装请求。更新操作会结束终端后再打开 APK 安装器。

## 工作区与进程

持久的用户和会话标识决定命令的工作目录。各工作区共享 Debian 根文件系统与主目录。Android UID 边界隔离伴生应用与 Gimi，工作区键在共享运行时内组织会话数据。

执行等待窗口只决定 Agent 何时收到结果。仍在运行的结果带有托管任务 ID。用空输入查询同一任务，按需提交输入，并在需要时显式停止任务。关闭环境会停止托管任务。停止任务会保留已写入的文件及已安装的软件包。初次等待期间取消调用会尝试停止已启动的任务。操作可能已经部分完成时，先检查任务或文件状态，再决定是否重试。

## 文档与 Skill

App 文档通过显式导入进入会话工作区。发布操作会把完成的产物复制回 App 工作区。系统文档选择器为用户提供独立的运行时文档访问入口。运行时 Skill 库保存已安装的 Skill，并在执行脚本前为会话准备所选 Skill。通过领域桥接契约和所属适配器维护这些链路。

按[验证矩阵](../testing/testing.md#默认验证范围)和 [Android 设备验证流程](../testing/android-device.md)选择检查。
