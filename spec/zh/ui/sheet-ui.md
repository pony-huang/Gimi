# 抽屉界面

[English](../../en/ui/sheet-ui.md) · 简体中文

> `:core:designsystem` 中的公共底部抽屉组件：高度模型、手势规则、插槽骨架、选择器入口与抽屉内分页规则，以及当前调用方清单。

## 为什么要有公共组件

过去每个抽屉各自长高度规则：写死的九成屏高、重复的两份 380dp 列表上限、92% / 560dp / 三分之二屏高，以及完全没有上限、能长到全屏的抽屉。半展开态还可能把操作条留在可视区之外。`GimiSheetBase` 用一套显式模型取代这些规则：抽屉是模态面板，内容永远撑不高它，唯一的改高度入口是顶部拖动横杆。

## 组件

| 组件 | 职责 |
|---|---|
| `GimiSheetBase` | 模态外壳、拖动横杆、连续高度、`header`/`footer`/`content` 插槽、inset |
| `GimiSheet` | 派生：`GimiSheetTitleRow` 标题行 + 主体 + 可选底部操作区 |
| `GimiSheetTitleRow` | 标题整行居中，左侧可选返回、右侧可选操作位 |
| `GimiSheetSearchRow` | 可选搜索行：胶囊输入框、清除按钮与框内尾部操作位 |
| `GimiSearchableSheetPage` | 抽屉内页面：标题行原位变形成搜索胶囊；状态由调用方持有 |
| `GimiSheetOptionRow` | 抽屉内的互斥选项行 |

组件都在 `core/designsystem/.../ui/components`。抽屉内的开关行使用 `ui/preference` 的 `PreferenceSwitchRow`，与设置页共用几何和整行开关交互。

## 高度模型

`SheetHeight` 要么是窗口高度的比例，要么是绝对值。`GimiSheetDefaults` 当前取 `InitialHeight = 0.5f`、`MaxHeight = 0.9f`，并硬限制 `MaxHeightFraction = 0.9f`。

```kotlin
GimiSheet(
    onDismissRequest = onDismiss,
    title = stringResource(R.string.chat_model_picker_title),
    initialHeight = SheetHeight.Fraction(0.6f),
    maxHeight = SheetHeight.Fraction(0.9f),
) { /* 主体 */ }
```

- **抽屉贴着内容长。** `initialHeight` 是主体的高度上限，不是强行拉出的高度：三个选项就只长到三行；长列表长到上限后在内部滚动。
- **上限是硬约束。** `resolveSheetHeights` 把 `maxHeight` 压到窗口的九成，调用方开不出全屏抽屉；`GimiSheetHeightTest` 锁住这条行为。
- **先给外壳留位置。** 横杆、标题区和底部操作区先测量，再从总上限里扣掉。首帧用 `ReservedChromeHeight` 临时收住主体，实测值回来后立即替换。`resolveChromeHeight` 与 `resolveBodyLimit` 负责计算，`LocalGimiSheetBodyMaxHeight` 把剩余上限传给可滚动子组件。
- **高度连续、没有档位。** 横杆可以停在零与上限之间的任意位置，松手就留在那里；把横杆一路拖到主体归零时关闭，下次打开仍从初始高度开始。
- **页面可以自己指定高度上限**（`height` 参数）。它优先于 `initialHeight`，下一次外部变更会清掉手动拖动结果。`ChatModelPickerSheet` 与 `RealtimeVoiceScreen` 用这种方式切换分页高度。

## 手势规则

- **只有拖动横杆能改高度。** 横杆是抽屉顶部 32dp 触控带（`GimiSheetDefaults.DragHandleTouchHeight`）。
- **内容滚动永远不带动抽屉。** `GimiSheetBase` 给 `ModalBottomSheet` 设置 `sheetGesturesEnabled = false`，抽屉里的列表滚的是列表。
- **键盘弹出也不改变抽屉高度。** Material3 模态外壳处理 `safeDrawing` inset，调用方不要在抽屉内自行添加 `navigationBarsPadding()` 或 `imePadding()`。可搜索页面退出搜索时会收起键盘。
- 关闭方式：点遮罩、按返回键，或者把横杆一路往下拖到主体归零。`GimiSheetController.hide { }` 在退场动画结束后执行代码，例如等抽屉消失后再提交选择。

## 插槽骨架

```text
┌─────────────────────────────┐
│           ═══════           │  拖动横杆（32dp 触控带）
│  返回     标题       操作    │  GimiSheetTitleRow：标题居中，两侧可选槽位
│  🔍  搜索输入框             │  GimiSheetSearchRow / GimiSearchableSheetPage（可选）
├─────────────────────────────┤
│                             │
│  主体——自己滚动             │  heightIn(max)，贴内容高度
│                             │
├─────────────────────────────┤
│  底部操作区（输入、操作）    │  固定在底部
└─────────────────────────────┘
```

标题行的水平留白取 `GimiListDefaults.HorizontalPadding`（16dp），与抽屉内列表卡片一致。标题相对整行居中，两侧按较宽槽位做对称安全区。右侧关闭按钮由调用方决定，不是外壳强制项：`ChatModelPickerSheet` 与 `WebCitationSheet` 放关闭图标，`ChatAddToChatSheet` 和可搜索选择页不放，改用遮罩/返回/下拉关闭。

主体 `Box` 由 `heightIn(max = effectiveBodyCap)` 收住。嵌套在 `Column`/`AnimatedContent` 里的滚动容器还应设置 `heightIn(max = LocalGimiSheetBodyMaxHeight.current)`；否则 viewport 可能和内容一样高，多出的行被裁掉且滚不动。`VoiceSettingsPage`、`GimiSearchableSheetPage` 和 `WebCitationSheet` 使用了这个 Local。短内容仍贴自身高度长。

## 选择器入口与抽屉内分页

选择器抽屉是“一个外壳、内部多页”，不是一叠独立抽屉。

- **入口即卡片行。** 打开子列表的入口与下方可选行共用 `GimiPickerItemRow`：左侧图标、标题、右侧箭头。
- **子列表是同一抽屉内的页面。** 标题与主体通过 `AnimatedContent` 滑动，外壳（遮罩、横杆、高度）保持不动，`BackHandler` 逐级返回。现成范式：`ChatModelPickerSheet`（`Providers` → `Service`）和 `RealtimeVoiceScreen`（`VoiceSheetPage`：`Settings` → `ModelPicker`/`VoicePicker`）。关闭再重开抽屉、或路由跳转，都会读成全新界面，破坏连贯性。
- **页面负责选择与当前项配置，一般不负责管理集合。** 选择行直接提交选择，也可以带思考强度等当前项控件；通用集合的创建／编辑／删除留在从设置进入的管理页，如 `ChatbotPromptSettingsScreen` 和模型设置各页面。例外：实时语音抽屉内的 `VoicePickerPage` 支持在当前语音模型作用域下新增与删除自定义音色。
- **同一选择器共用一份选择页面。** 实时语音设置页的音色子页嵌入 `VoicePickerPage`；音色模型和音色选择页嵌入 `GimiSearchableSheetPage`。不要各长一份副本。

## 存量抽屉

| 抽屉 | 位置 | 初始／最大行为 |
|---|---|---|
| 聊天模型选择 | `feature/chat` `ChatModelPickerSheet` | 60%／90% |
| 添加到对话 | `feature/chat` `ChatAddToChatSheet` | 90%／90%；工具列表随 `LocalGimiSheetBodyMaxHeight` 自适应剩余高度 |
| 权限模式 | `feature/chat` `ChatPermissionModeSheet` | 28%／60% |
| Realtime 语音抽屉 | `feature/chat` `RealtimeVoiceScreen` | 设置与选择页 90% |
| 网页引用来源 | `feature/chat` `ChatWebCitations` | `GimiSheet` 默认值：50%／90% |

未迁移：`feature/assistant` 的助手界面是非获焦 `Popup` 承载的胶囊/面板，同一套 Composable 也用于悬浮窗和锁屏宿主，并自带手势。`feature/modelsettings` 的音色管理与选择使用独立全屏路由 `DefaultVoicePickerRoute`，不是底部抽屉。

## 下次改动前先看

- 抽屉永远不能到全屏高度。要改 `GimiSheetDefaults.MaxHeightFraction` 得说得出理由，并让 `GimiSheetHeightTest` 继续绿。
- 不要在 `GimiSheetDragHandle` 之外给横杆区域加 `Modifier.clickable`；拖拽手势在那里。
- 把可滚动内容放在主体槽里。短列表用 `Column + verticalScroll` 贴内容长，`LazyColumn` 在有界高度下会撑满主体；父级给无界高度的滚动容器要用 `LocalGimiSheetBodyMaxHeight` 限高。
- 新增分页时保持标题与主体使用同一份 `AnimatedContent` 过渡规格，现有调用方都是成对动画。
- `GimiSheetController.hide { }` 用来在退场动画结束后再做事。

## 相关

- [视觉语言](visual-language.md) —— 公共画布色与圆角处理。
- [UI 变更评审流程](ui-change-review.md) —— 抽屉改动如何先做预览验证。
