# 屏幕实现规范

[English](../../en/ui/screen-implementation.md) · 简体中文

适用于实现或评审 Compose UI 的开发者和代理。涉及界面外观、交互或动效的变更，实施前先遵循[UI 变更评审流程](ui-change-review.md)。

## 状态与职责

- 每个屏幕公开一个不可变的 `*UiState`。用户意图通过 `*Action`、`*UiAction` 或明确的同步回调传入，不在组件内部再开一条状态通道。
- Route 用 `collectAsStateWithLifecycle` 收集状态，负责导航、Toast/Snackbar、Activity Result、权限、打开 URL 等 Android/UI 副作用。
- 新屏幕与业务组件应保持无状态：状态由参数传入，事件通过回调发出；不获取 ViewModel、仓库或 `Context`，也不启动业务协程。现有 `PluginSettingsScreen`、`PluginConfigScreen`、`PluginDetailScreen`、`PluginSubscriptionScreen`、`AddServiceScreen` 仍通过 `hiltViewModel()` 和 `LocalContext` 兼容旧结构；新代码不要复制这套写法，改动这些屏幕时顺手收敛。
- 加载、测试、刷新、提示等临时业务状态由 ViewModel 持有；分支业务规则和跨仓储操作由 use case 负责。
- 每个契约只保留一种反馈机制。简单的一次性反馈可以放在 UiState 的可空 `notice` 字段中，并由显式的 `ConsumeNotice` action 清除（`SkillsSettingsUiState`、`SkillsSettingsAction.ConsumeNotice`）。命令类工作使用显式 effect flow，由 Route 消费：`SettingsEffect`、`LogsEffect`、`UpdateEffect`、`A2aSettingsEffect`、`McpSettingsEffect`、`ModelServiceDetailEffect`、`PluginSettingsEffect`、`SessionExportEffect` 以及聊天侧各类 effect。打开系统页面、启动安装器、选择文件、导航命令都走这条通道；Android 副作用只发生在消费 effect 的 Route（或目前仍承担 Route 职责的旧 Screen）。
- 流驱动的 `uiState` 优先使用 `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)`，让上游在订阅暂停后停止收集。其他共享策略需要有明确理由。
- `:core:designsystem` 组件使用固定数据独立预览，不引用 ViewModel、仓库、导航、Toast、网络调用或业务协程。已批准的例外是服务商图标映射，以及带字符串和 `:domain:voice` 类型的共享 `VoicePickerPage` 及音色选择器展示辅助函数。见[模块边界](../../../AGENTS.md#mandatory-boundaries)。

## 主题和窗口边距

- 除非改动明确要求，保留现有主题 token、尺寸、文案、无障碍语义和窗口边距。使用 Material 3 或设计系统 token 表达颜色。
- 组件需要按应用内深浅主题分支时读取 `LocalGimiDarkTheme.current`。不要为应用可控图标使用 `isSystemInDarkTheme()` 或 `res/drawable-night/`：用户锁定的主题可能和系统 `uiMode` 不一致。`RealtimeVoiceScreen` 里现有的 `voiceScene(colors)` 通过 `ColorScheme` 亮度推导场景，属于存量实现，不要复制到新组件。
- Edge-to-edge UI 使用合适的边距，例如 `statusBarsPadding`、`navigationBarsPadding` 或 `safeDrawingPadding`，让控件和主要内容避开状态栏、刘海、导航栏和手势区，并进行视觉验证。

## 国际化

- 默认语言为中文（`values/`），英文位于 `values-en/`。模块维护自己的两份 `strings.xml`，与业务无关的共用文案归 `:core:designsystem` 所有。
- 生产代码里用户可见的 `Text`、内容描述、对话框和输入字段文案、Toast 都使用 `stringResource(R.string.xxx)`。`@Preview` 固定数据、画廊/设计预览页和已经本地化的领域文本除外。
