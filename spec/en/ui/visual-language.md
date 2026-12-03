English · [简体中文](../../zh/ui/visual-language.md)

# Gimi visual language: Material 3 monochrome ink-gray

Audience: agents and developers designing Gimi UI, previews, illustrations, diagrams, and other branded visual artifacts.

This specification describes the target visual language and the current `:core:designsystem` implementation. `Color.kt`, `Shape.kt`, `Type.kt`, `Theme.kt`, and `UserBubbleTheme.kt` hold the executable theme. New screens consume semantic roles rather than copying hex literals into features; when implementation and target differ, update the theme implementation explicitly or record a scoped exception. Maintain light, dark, and interaction-state previews according to the [UI change review](ui-change-review.md).

## Scope and visual direction

Use a Material Design 3 **Monochrome Ink-Gray (黑白墨灰)** language: paper-white and deep-ink canvases, a five-step ink-gray `surfaceContainer` ramp, and high-contrast ink-black (`#18181B` light) / paper-white (`#F4F4F6` dark) primary actions that mirror Gimi's flat monochrome day/night mark. Conversation content remains visually dominant. Establish hierarchy through luminance, M3 tonal containers, weight, spacing, shape, and icons rather than decorative chromatic accents.

This is Gimi's own product visual language. It does not imply partnership, affiliation, or endorsement by any third-party brand. Preserve the Gimi name, product mark, and existing component geometry; never substitute a third-party service name or mark for Gimi's product identity.

1. **Paper-white and deep-ink foundation**: `#FAFAFA` light background, `#0D0D0F` dark background; cards, sheets, and message bubbles use the M3 surface-container ramp.
2. **Monochrome primary emphasis**: primary actions, active switches, mode thumbs, and selected indicators are `#18181B` in light and `#F4F4F6` in dark; selected containers are `#E4E4E7` / `#2C2C31`.
3. **Content first**: long assistant replies stay on the open reading canvas; user bubbles use `surfaceContainerHighest` (`#E0E0E5` / `#2E2E33`).
4. **Independent semantics**: keep standard M3 error semantics and third-party provider brand colors. Convey state through text, icons, or shape as well as color.
5. **Legibility first**: interactive `outline` (`#71717A` / `#8A8A93`) is strong enough for the M3 3:1 non-text contrast requirement; decorative dividers use `outlineVariant` (`#D4D4D8` / `#2E2E33`).

## Source of truth and assets

All source paths are relative to the repository root.

- `core/designsystem/src/main/java/github/ponyhuang/gimi/ui/theme/Color.kt`: palette constants, including `BrandBlue` reserved for `VoiceOrb`.
- `core/designsystem/src/main/java/github/ponyhuang/gimi/ui/theme/Shape.kt`: `GimiShapes` M3 corner tokens.
- `core/designsystem/src/main/java/github/ponyhuang/gimi/ui/theme/Theme.kt`: `GimiLightColorScheme`, `GimiDarkColorScheme`, `GimiTheme`, and `LocalGimiDarkTheme`.
- `core/designsystem/src/main/java/github/ponyhuang/gimi/ui/theme/Type.kt`: the M3 type scale.
- `core/designsystem/src/main/java/github/ponyhuang/gimi/ui/theme/UserBubbleTheme.kt`: user-bubble roles injected through `LocalUserBubbleColors`.
- `core/designsystem/src/main/java/github/ponyhuang/gimi/ui/components/` and `ui/preference/`: shared switches, fields, search field, sheets, picker rows, and grouped cards.
- `docs/icon-light.png`, `docs/icon-dark.png`, and source artwork `docs/icon.webp`: the README uses `<picture>` with `prefers-color-scheme` to select the light/dark transparent-background mark. Keep the artwork, proportions, transparency, and clear space; add no gradients or shadows.

`GimiTheme` provides `LocalGimiDarkTheme` from the in-app theme, which may be locked by the user. Components that need a theme-specific non-color branch read that local. Do not use `isSystemInDarkTheme()` or `res/drawable-night/` for in-app icon selection. `RealtimeVoiceScreen.voiceScene(colors)` is an existing scene helper derived from `ColorScheme` luminance; do not copy it into new components.

`BrandBlue = #4D6BFE` is used only for the realtime voice orb particle tint in `VoiceOrb.kt`, never as the general UI primary color.

## Core palette and theme roles

These tables are the shared target for app UI and external visual artifacts. App UI consumes semantic roles; external visuals may use the literals directly.

| Semantic role / constant | Light | Dark | Usage |
|---|---|---|---|
| `primary` (`BrandPrimaryLight` / `BrandPrimaryDark`) | `#18181B` | `#F4F4F6` | Filled buttons, active switches, mode thumbs, checkmarks, focus borders |
| `onPrimary` | `#FFFFFF` | `#111113` | Always pair with `primary` |
| `primaryContainer` | `#E4E4E7` | `#2C2C31` | Selected picker rows, active segmented buttons, tonal containers |
| `onPrimaryContainer` | `#111113` | `#F4F4F6` | Pair with `primaryContainer` from the same theme |
| `secondary` (`InkSecondary*`) | `#52525B` | `#A1A1AA` | Secondary actions and filter controls |
| `onSecondary` | `#FFFFFF` | `#18181B` | Pair with `secondary` |
| `secondaryContainer` | `#ECECEF` | `#252529` | `FilledTonalButton`, preference icon badges, info banners, model capsules |
| `onSecondaryContainer` | `#18181B` | `#E4E4E7` | Pair with `secondaryContainer` |
| `tertiary` (`InkTertiary*`) | `#3F4850` | `#B8C2CC` | Graphite accent for auxiliary badges and tags |
| `onTertiary` | `#FFFFFF` | `#1F272E` | Pair with `tertiary` |
| `tertiaryContainer` | `#E2E7EC` | `#303840` | Auxiliary badge containers |
| `onTertiaryContainer` | `#141C22` | `#E2E7EC` | Pair with `tertiaryContainer` |
| `background` / `surface` | `#FAFAFA` | `#0D0D0F` | Default page canvas |
| `surfaceVariant` | `#E4E4E7` | `#27272A` | Secondary containers and track backgrounds |
| `onSurface` / `onBackground` | `#111113` | `#F4F4F6` | Titles, body text, primary icons |
| `onSurfaceVariant` | `#52525B` | `#A1A1AA` | Supporting copy, timestamps, secondary icons |
| `outline` | `#71717A` | `#8A8A93` | Accessible boundary for fields, outlined buttons, segments, unchecked switches |
| `outlineVariant` | `#D4D4D8` | `#2E2E33` | Inset dividers and subtle card borders |
| `error` / `onError` | `#BA1A1A` / `#FFFFFF` | `#FFB4AB` / `#690005` | Error semantics with an icon or text |
| `errorContainer` / `onErrorContainer` | `#FFDAD6` / `#410002` | `#93000A` / `#FFDAD6` | Error banners and containers |
| `preferenceCanvasColor()` | `#F4F4F5` | `#0D0D0F` | Settings and sheet canvas (`surfaceContainerLow` light / `surface` dark) |
| `preferenceGroupCardColor()` | `#FFFFFF` | `#161618` | Settings group card (`surfaceContainerLowest` light / `surfaceContainerLow` dark) |
| User-message container | `#E0E0E5` | `#2E2E33` | `surfaceContainerHighest` via `LocalUserBubbleColors` |
| User-message text | `#111113` | `#F4F4F6` | Paired through `LocalUserBubbleColors` |

### M3 surface-container ramp

| Role | Light | Dark |
|---|---|---|
| `surfaceDim` | `#DADADD` | `#0D0D0F` |
| `surfaceBright` | `#FFFFFF` | `#34343A` |
| `surfaceContainerLowest` | `#FFFFFF` | `#08080A` |
| `surfaceContainerLow` | `#F4F4F5` | `#161618` |
| `surfaceContainer` | `#EFEFF1` | `#1C1C1F` |
| `surfaceContainerHigh` | `#E8E8EC` | `#242428` |
| `surfaceContainerHighest` | `#E0E0E5` | `#2E2E33` |

## Typography, shape, and components

- `Type.kt` defines the M3 scale: `headlineSmall` 24sp SemiBold, `titleLarge` 20sp SemiBold, `titleMedium` 16sp Medium, `titleSmall` 14sp SemiBold, `bodyLarge` 16sp Regular, `bodyMedium` 14sp Regular, `bodySmall` 12sp Regular, `labelLarge` 14sp SemiBold, `labelMedium` 12sp Medium, and `labelSmall` 11sp Medium.
- `Shape.kt` defines `GimiShapes`: `extraSmall` 4dp, `small` 8dp, `medium` 12dp, `large` 16dp, `extraLarge` 28dp.
- `PreferenceGroupCard`, `GimiPickerItemRow`, the plugin row card in `feature/plugin`, and user message bubbles use `MaterialTheme.shapes.large` (16dp).
- `PreferenceTextField` uses `OutlinedTextField` with `MaterialTheme.shapes.medium` (12dp), `outline` unfocused border, and `primary` focused border.
- `GimiSearchField` uses `CircleShape` with a `surfaceContainerHigh` container.
- `GimiSheetBase` uses 28dp top corners and `ChatComposer` uses 28dp corners; the current implementations use `RoundedCornerShape(28.dp)` rather than reading the token directly. Keep them aligned with `extraLarge`.
- `GimiSwitch` draws a 44×26dp M3 track inside a 48dp touch target: unchecked uses `surfaceContainerHighest` fill, `1.5.dp outline` border, and a 14dp `outline` thumb; checked uses `primary` fill and an 18dp `onPrimary` thumb.
- Use `LocalGimiDarkTheme.current` for app-theme branches; do not add luminance-based branching to new components.

## Marks and third-party boundaries

- Keep the Gimi name and the existing mark (`docs/icon-light.png`, `docs/icon-dark.png`, launcher assets). The README selects the transparent light/dark assets with `prefers-color-scheme`.
- `LLMModelServiceIcon` draws provider marks on a fully transparent container, selecting resources from `LocalGimiDarkTheme`. DeepSeek/MiniMax/GLM/Gemini use the same brand-color artwork in both themes. OpenAI, Anthropic, and XiaomiMiMo have explicit inverted `*_night` resources for dark mode. Kimi uses a black monochrome mark in light mode and its brand-color `*_night` mark in dark mode. Qwen switches to a light-blue `*_night` variant because its brand blue has insufficient contrast on dark surfaces. Unknown services fall back to `SmartToy` tinted with `onSurfaceVariant`.
- Plugin-store icons in `feature/plugin` follow the same code-selected convention (`ic_plugin_maps_night`, `ic_plugin_v2ex_night`).
- Do not use `res/drawable-night/` qualifiers for in-app provider or plugin icons: those resolve from system `uiMode`, which can disagree with the user's in-app theme. Dark variants are selected in code from `LocalGimiDarkTheme`.
