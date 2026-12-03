简体中文 · [English](../../en/ui/visual-language.md)

# Gimi 视觉语言：Material 3 黑白墨灰主题

读者：设计 Gimi UI、预览、插画、示意图及其他品牌视觉产物的代理与开发者。

本文描述目标视觉语言，并与当前 `:core:designsystem` 实现对齐。`Color.kt`、`Shape.kt`、`Type.kt`、`Theme.kt`、`UserBubbleTheme.kt` 是可执行的主题来源。新增界面消费语义角色，不把十六进制颜色复制进 feature；实现与目标不一致时，显式更新主题实现或记录有范围的例外。界面改动按[UI 变更评审流程](ui-change-review.md)维护浅色、深色和交互状态预览。

## 适用范围与视觉方向

采用 Material Design 3 **黑白墨灰（Monochrome Ink-Gray）** 视觉语言：宣纸白与徽墨黑为底，构建 5 级墨灰 `surfaceContainer` 色阶，主操作色在浅色用浓墨黑（`#18181B`）、深色用宣纸白（`#F4F4F6`），与 Gimi 昼夜反转的扁平黑白标志统一。对话内容始终是视觉中心；通过明度、M3 容器色阶、字重、间距、圆角和图标建立层级，不依赖额外高饱和装饰。

本方案仅定义 Gimi 自身的产品视觉语言，不构成与任何第三方品牌的联名、隶属或官方授权声明。保留 Gimi 名称、产品标志和既有组件几何，不以第三方服务名称或标识替代 Gimi 的产品身份。

1. **宣白与徽墨为底**：浅色主背景 `#FAFAFA`，深色主背景 `#0D0D0F`；卡片、抽屉和消息气泡使用 M3 表面容器色阶。
2. **黑白墨灰主强调**：主按钮、激活开关、模式滑块和选中对勾在浅色下用 `#18181B`、深色下用 `#F4F4F6`；选中容器为 `#E4E4E7` / `#2C2C31`。
3. **内容优先**：长篇助手回复直接铺在开放阅读画布上；用户气泡使用 `surfaceContainerHighest`（`#E0E0E5` / `#2E2E33`）。
4. **语义独立**：保留标准 M3 错误语义及第三方服务商品牌色；状态同时通过文字、图标或形状表达。
5. **可读性优先**：交互描边 `outline`（`#71717A` / `#8A8A93`）满足 M3 3:1 非文字对比度要求；装饰性分隔线使用 `outlineVariant`（`#D4D4D8` / `#2E2E33`）。

## 依据与素材

以下路径均相对仓库根目录：

- `core/designsystem/src/main/java/github/ponyhuang/gimi/ui/theme/Color.kt`：调色板常量，包括只保留给 `VoiceOrb` 的 `BrandBlue`。
- `core/designsystem/src/main/java/github/ponyhuang/gimi/ui/theme/Shape.kt`：`GimiShapes` M3 圆角令牌。
- `core/designsystem/src/main/java/github/ponyhuang/gimi/ui/theme/Theme.kt`：`GimiLightColorScheme`、`GimiDarkColorScheme`、`GimiTheme` 与 `LocalGimiDarkTheme`。
- `core/designsystem/src/main/java/github/ponyhuang/gimi/ui/theme/Type.kt`：完整的 M3 排版字阶。
- `core/designsystem/src/main/java/github/ponyhuang/gimi/ui/theme/UserBubbleTheme.kt`：通过 `LocalUserBubbleColors` 注入的用户气泡角色。
- `core/designsystem/src/main/java/github/ponyhuang/gimi/ui/components/` 及同级 `ui/preference/`：统一开关、输入框、搜索框、抽屉、选择行与分组卡片。
- `docs/icon-light.png`、`docs/icon-dark.png` 与源图 `docs/icon.webp`：README 通过 `<picture>` 的 `prefers-color-scheme` 选择浅/深色透明底标志。保持图形、比例、透明度与净空，不加渐变或阴影。

`GimiTheme` 按应用内主题提供 `LocalGimiDarkTheme`，该主题可能被用户锁定，未必等于系统 `uiMode`。组件需要按深浅主题做非颜色分支时读取这个 Local，不要用 `isSystemInDarkTheme()` 或 `res/drawable-night/` 选择应用内图标。`RealtimeVoiceScreen.voiceScene(colors)` 是存量场景辅助函数，按 `ColorScheme` 亮度推导，属于已有例外，不要复制到新组件。

`BrandBlue = #4D6BFE` 只用于 `VoiceOrb.kt` 中实时语音粒子球的着色，不作为常规 UI 主色。

## 核心色板与主题角色

下表是实现与外部视觉产物的统一目标。应用内消费语义角色，外部产物可直接使用字面量。

| 语义角色／常量 | 浅色 | 深色 | 使用规则 |
|---|---|---|---|
| 主操作 `primary`（`BrandPrimaryLight` / `BrandPrimaryDark`） | `#18181B` | `#F4F4F6` | 填充按钮、激活开关、模式滑块、选中对勾、聚焦描边 |
| `onPrimary` | `#FFFFFF` | `#111113` | 必须与 `primary` 成对使用 |
| 主色容器 `primaryContainer` | `#E4E4E7` | `#2C2C31` | 选中行、激活分段按钮、主色轻量容器 |
| `onPrimaryContainer` | `#111113` | `#F4F4F6` | 与同主题 `primaryContainer` 成对使用 |
| 次级色 `secondary`（`InkSecondary*`） | `#52525B` | `#A1A1AA` | 次级操作与筛选控件 |
| `onSecondary` | `#FFFFFF` | `#18181B` | 与 `secondary` 成对使用 |
| 次级容器 `secondaryContainer` | `#ECECEF` | `#252529` | `FilledTonalButton`、设置图标圆底、信息横幅、模型胶囊 |
| `onSecondaryContainer` | `#18181B` | `#E4E4E7` | 与 `secondaryContainer` 成对使用 |
| 第三色 `tertiary`（`InkTertiary*`） | `#3F4850` | `#B8C2CC` | 石墨青灰微冷调，用于辅助徽章与标签 |
| `onTertiary` | `#FFFFFF` | `#1F272E` | 与 `tertiary` 成对使用 |
| 第三色容器 `tertiaryContainer` | `#E2E7EC` | `#303840` | 辅助徽章容器 |
| `onTertiaryContainer` | `#141C22` | `#E2E7EC` | 与 `tertiaryContainer` 成对使用 |
| 主背景与表面 `background` / `surface` | `#FAFAFA` | `#0D0D0F` | 默认页面画布 |
| 表面变体 `surfaceVariant` | `#E4E4E7` | `#27272A` | 次级容器与滑轨底色 |
| 主要文字 `onSurface` / `onBackground` | `#111113` | `#F4F4F6` | 标题、正文、主要图标 |
| 次要文字 `onSurfaceVariant` | `#52525B` | `#A1A1AA` | 辅助说明、时间、次级图标 |
| 交互描边 `outline` | `#71717A` | `#8A8A93` | 输入框、描边按钮、分段按钮、未选中开关的可访问边界 |
| 装饰描边 `outlineVariant` | `#D4D4D8` | `#2E2E33` | 列表内缩分隔线与卡片细描边 |
| 错误 `error` / `onError` | `#BA1A1A` / `#FFFFFF` | `#FFB4AB` / `#690005` | 仅表达错误语义，并配图标或文字 |
| 错误容器 `errorContainer` / `onErrorContainer` | `#FFDAD6` / `#410002` | `#93000A` / `#FFDAD6` | 错误横幅与错误容器 |
| 设置画布 `preferenceCanvasColor()` | `#F4F4F5` | `#0D0D0F` | 设置页与抽屉画布（浅色 `surfaceContainerLow` / 深色 `surface`） |
| 设置分组卡片 `preferenceGroupCardColor()` | `#FFFFFF` | `#161618` | 设置分组卡片（浅色 `surfaceContainerLowest` / 深色 `surfaceContainerLow`） |
| 用户消息容器 | `#E0E0E5` | `#2E2E33` | 通过 `LocalUserBubbleColors` 对齐 `surfaceContainerHighest` |
| 用户消息文字 | `#111113` | `#F4F4F6` | 通过 `LocalUserBubbleColors` 配对 |

### M3 表面容器色阶

| 角色 | 浅色 | 深色 |
|---|---|---|
| `surfaceDim` | `#DADADD` | `#0D0D0F` |
| `surfaceBright` | `#FFFFFF` | `#34343A` |
| `surfaceContainerLowest` | `#FFFFFF` | `#08080A` |
| `surfaceContainerLow` | `#F4F4F5` | `#161618` |
| `surfaceContainer` | `#EFEFF1` | `#1C1C1F` |
| `surfaceContainerHigh` | `#E8E8EC` | `#242428` |
| `surfaceContainerHighest` | `#E0E0E5` | `#2E2E33` |

## 字体、形状与组件

- `Type.kt` 定义 M3 字阶：`headlineSmall` 24sp SemiBold、`titleLarge` 20sp SemiBold、`titleMedium` 16sp Medium、`titleSmall` 14sp SemiBold、`bodyLarge` 16sp Regular、`bodyMedium` 14sp Regular、`bodySmall` 12sp Regular、`labelLarge` 14sp SemiBold、`labelMedium` 12sp Medium、`labelSmall` 11sp Medium。
- `Shape.kt` 定义 `GimiShapes`：`extraSmall` 4dp、`small` 8dp、`medium` 12dp、`large` 16dp、`extraLarge` 28dp。
- `PreferenceGroupCard`、`GimiPickerItemRow`、`feature/plugin` 中的插件行卡片和用户消息气泡使用 `MaterialTheme.shapes.large`（16dp）。
- `PreferenceTextField` 使用 `OutlinedTextField` 与 `MaterialTheme.shapes.medium`（12dp），未聚焦描边为 `outline`，聚焦描边为 `primary`。
- `GimiSearchField` 使用 `CircleShape` 与 `surfaceContainerHigh` 容器色。
- `GimiSheetBase` 使用 28dp 顶部圆角，`ChatComposer` 使用 28dp 四角圆角；当前代码直接写 `RoundedCornerShape(28.dp)`，未读取 token，改动时保持与 `extraLarge` 对齐。
- `GimiSwitch` 在 48dp 触控盒内绘制 44×26dp M3 轨道：未选中为 `surfaceContainerHighest` 底 + `1.5.dp outline` 描边 + 14dp `outline` 拇指；选中为 `primary` 底 + 18dp `onPrimary` 拇指。
- 应用主题分支读取 `LocalGimiDarkTheme.current`，不要在新组件里引入按亮度判断的分支。

## 标志与第三方边界

- 保留 Gimi 名称和现有标志（`docs/icon-light.png`、`docs/icon-dark.png` 及各密度启动图标）。README 用 `prefers-color-scheme` 选择透明底浅/深标志。
- `LLMModelServiceIcon` 将服务商标识放在完全透明容器上，并通过 `LocalGimiDarkTheme` 显式选资源：DeepSeek / MiniMax / GLM / Gemini 深浅共用品牌原色；OpenAI / Anthropic / XiaomiMiMo 深色使用显式 `*_night` 反白资源；Kimi 浅色为黑色单色、深色为品牌彩色 `*_night`；Qwen 因品牌蓝在深色底对比度不足，深色改用浅蓝 `*_night`。未知服务回退到 `SmartToy`，tint 取 `onSurfaceVariant`。
- `feature/plugin` 的插件商店图标遵循同一代码选择约定（`ic_plugin_maps_night`、`ic_plugin_v2ex_night`）。
- 应用内服务商和插件图标禁止使用 `res/drawable-night/` 限定符：该限定符按系统 `uiMode` 解析，可能与用户锁定的应用主题不一致。深色变体一律由代码依据 `LocalGimiDarkTheme` 选择。
