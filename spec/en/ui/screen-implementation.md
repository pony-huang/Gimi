# Screen implementation

English · [简体中文](../../zh/ui/screen-implementation.md)

For developers and agents implementing or reviewing Compose UI. For changes to visible UI, interaction, or motion, follow the [UI change review](ui-change-review.md) before implementation.

## State and ownership

- A screen exposes one immutable `*UiState`. User intent enters through a `*Action`/`*UiAction` contract or explicit synchronous callbacks; do not invent a second state channel inside a component.
- Route composables collect state with `collectAsStateWithLifecycle` and own navigation, Toast/Snackbar delivery, activity results, permissions, URL opening, and other Android/UI side effects.
- Prefer stateless screen bodies and business components: state enters as parameters, events leave as callbacks. They do not fetch ViewModels, repositories, or `Context`, and do not launch business coroutines. `PluginSettingsScreen`, `PluginConfigScreen`, `PluginDetailScreen`, `PluginSubscriptionScreen`, and `AddServiceScreen` still accept `hiltViewModel()` and use `LocalContext` as existing compatibility patterns; do not copy that pattern into new screens, and retire it when touching those screens.
- ViewModels own loading, testing, refreshing, notices, and other ephemeral business-operation state. Use cases own branching business rules and cross-repository operations.
- Use one feedback mechanism per contract. Simple one-shot feedback may live in a nullable `notice` field on the screen's UiState and be cleared by an explicit `ConsumeNotice` action (`SkillsSettingsUiState`, `SkillsSettingsAction.ConsumeNotice`). Command-class work uses an explicit effect flow that the Route consumes: `SettingsEffect`, `LogsEffect`, `UpdateEffect`, `A2aSettingsEffect`, `McpSettingsEffect`, `ModelServiceDetailEffect`, `PluginSettingsEffect`, `SessionExportEffect`, and the chat effects. System-page launches, installers, file choosers, and navigation commands belong here; Android side effects happen only at the consuming Route (or the legacy screen that currently owns the Route responsibilities).
- Prefer `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)` for stream-backed `uiState`, so paused subscriptions stop upstream collection. Any other sharing policy needs a recorded reason.
- `:core:designsystem` components stay independently previewable with fixture data and reference no ViewModels, repositories, navigation, Toast, network calls, or business coroutines. The approved design-system exceptions are the provider icon mapping and the shared `VoicePickerPage` and voice picker presentation helpers with their strings and `:domain:voice` types. See [Mandatory boundaries](../../../AGENTS.md#mandatory-boundaries).

## Theming and insets

- Preserve existing theme tokens, dimensions, copy, accessibility semantics, and insets unless explicitly changing them. Use Material 3/design-system tokens instead of hard-coded UI colors.
- Read `LocalGimiDarkTheme.current` when a component must branch on the in-app light/dark theme. Do not use `isSystemInDarkTheme()` or `res/drawable-night/` for app-controlled icons; the user can lock a theme that differs from the system `uiMode`. The existing `voiceScene(colors)` helper in `RealtimeVoiceScreen` derives from `ColorScheme` luminance; do not copy that pattern into new components.
- Edge-to-edge UI must keep controls and primary content clear of status bars, cutouts, navigation bars, and gesture areas using appropriate insets such as `statusBarsPadding`, `navigationBarsPadding`, or `safeDrawingPadding`; verify visually.

## Localization

- Default locale is Chinese (`values/`); English is in `values-en/`. Each module owns both `strings.xml` files; shared business-agnostic copy belongs in `:core:designsystem`.
- Production user-facing `Text`, content descriptions, dialog/field copy, and surfaced Toasts use `stringResource(R.string.xxx)`. `@Preview` fixtures, gallery/design-preview screens, and already-localized domain text are exempt.
