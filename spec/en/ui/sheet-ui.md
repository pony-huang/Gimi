# Sheet UI

[简体中文](../../zh/ui/sheet-ui.md) · English

> Shared bottom-sheet components in `:core:designsystem`: height model, gesture rules, slot skeleton, picker entry and in-sheet paging rules, and the current caller list.

## Why a shared component

The app used to grow independent height rules for each sheet: hard-coded 90 % screens, duplicated 380 dp list caps, 92 % / 560 dp / two-thirds caps, and sheets with no cap that could reach full screen. A half-expanded state could leave the action row outside the visible area. `GimiSheetBase` replaces those rules with one explicit model: the sheet is a modal surface, content cannot push it taller, and only the top drag handle changes its height.

## Components

| Component | Role |
|---|---|
| `GimiSheetBase` | Modal shell, drag handle, continuous height, `header`/`footer`/`content` slots, insets |
| `GimiSheet` | Derived: `GimiSheetTitleRow` header + body + optional footer |
| `GimiSheetTitleRow` | Centered title with optional leading navigation and trailing action slots |
| `GimiSheetSearchRow` | Optional search row: capsule field, clear button, and in-field trailing slot |
| `GimiSearchableSheetPage` | In-sheet page where the title row morphs into a search capsule; state is hoisted to the caller |
| `GimiSheetOptionRow` | Mutually exclusive option rows inside a sheet |

All live under `core/designsystem/.../ui/components`. Switch rows inside sheets use `PreferenceSwitchRow` from `ui/preference`, shared with settings for one geometry and row-level toggle interaction.

## Height model

`SheetHeight` is either a fraction of the window height or an absolute value. `GimiSheetDefaults` currently uses `InitialHeight = 0.5f`, `MaxHeight = 0.9f`, and a hard `MaxHeightFraction = 0.9f`.

```kotlin
GimiSheet(
    onDismissRequest = onDismiss,
    title = stringResource(R.string.chat_model_picker_title),
    initialHeight = SheetHeight.Fraction(0.6f),
    maxHeight = SheetHeight.Fraction(0.9f),
) { /* body */ }
```

- **The sheet hugs its content.** `initialHeight` is the body's upper bound, not a forced height: three options produce a three-row sheet; a long list reaches the bound and scrolls inside it.
- **The maximum is a hard cap.** `resolveSheetHeights` clamps `maxHeight` to 90 % of the window, so callers cannot open a full-screen sheet. `GimiSheetHeightTest` locks this behavior.
- **Chrome is reserved before the body is laid out.** The drag handle, header, and footer are measured and subtracted from the maximum first. On the first frame `ReservedChromeHeight` holds the body back; measured heights replace it as soon as they arrive. `resolveChromeHeight` and `resolveBodyLimit` implement this, and `LocalGimiSheetBodyMaxHeight` carries the remaining bound to scrollable children.
- **Height is continuous, with no detents.** The handle rests anywhere between zero and the bound and stays where it is released. Dragging the handle down until the body reaches zero dismisses the sheet; reopening starts from the initial height again.
- **A page may set its own bound** with the `height` parameter. It wins over `initialHeight`, and the next external change clears any manual drag. `ChatModelPickerSheet` and `RealtimeVoiceScreen` use this for per-page heights.

## Gesture rules

- **Only the drag handle changes height.** The handle is a 32 dp touch strip at the top of the sheet (`GimiSheetDefaults.DragHandleTouchHeight`).
- **Content scrolling never moves the sheet.** `GimiSheetBase` sets `sheetGesturesEnabled = false` on `ModalBottomSheet`, so a list inside the sheet scrolls the list, not the sheet.
- **The keyboard does not resize the sheet.** Material3's modal shell handles `safeDrawing` insets; callers must not add `navigationBarsPadding()` or `imePadding()` inside a sheet. Search pages hide the keyboard when they exit search.
- Dismissal comes from the scrim, the back button, or dragging the handle down until the body reaches zero. `GimiSheetController.hide { }` runs code after the exit animation, for example committing a selection only after the sheet is gone.

## Slot skeleton

```text
┌─────────────────────────────┐
│           ═══════           │  drag handle (32 dp touch strip)
│  back     Title      action │  GimiSheetTitleRow: centered title, two optional slots
│  🔍  search field           │  GimiSheetSearchRow / GimiSearchableSheetPage (optional)
├─────────────────────────────┤
│                             │
│  body — scrolls on its own  │  heightIn(max), hugs content
│                             │
├─────────────────────────────┤
│  footer (input, actions)    │  fixed at the bottom
└─────────────────────────────┘
```

The title row's horizontal inset is `GimiListDefaults.HorizontalPadding` (16 dp), matching list cards inside the sheet. Its title is centered across the full row, with a symmetric safe area sized to the wider slot. A trailing close action is a caller decision, not a shell requirement: `ChatModelPickerSheet` and `WebCitationSheet` use a trailing close icon, while `ChatAddToChatSheet` and the searchable picker pages omit it and rely on scrim/back/drag dismissal.

The body `Box` is bounded by `heightIn(max = effectiveBodyCap)`. A scroll container nested in `Column`/`AnimatedContent` should also set `heightIn(max = LocalGimiSheetBodyMaxHeight.current)`; without it the viewport can match content height, leaving rows clipped and unscrollable. `VoiceSettingsPage`, `GimiSearchableSheetPage`, and `WebCitationSheet` use this local. Short content still hugs its own height.

## Picker entries and in-sheet pages

A picker sheet is one shell with pages inside, not a stack of separate sheets.

- **Entries are card rows.** A row that opens a sub-list uses `GimiPickerItemRow` like the selectable rows below it: leading icon, title, trailing chevron.
- **Sub-lists are pages in the same sheet.** Title and body slide through `AnimatedContent` while the shell (scrim, handle, height) stays put, and `BackHandler` returns one level. Canonical patterns: `ChatModelPickerSheet` (`Providers` → `Service`) and `RealtimeVoiceScreen` (`VoiceSheetPage`: `Settings` → `ModelPicker`/`VoicePicker`). Dismissing and reopening a sheet, or jumping to a route, reads as a new surface and breaks continuity.
- **Pages select; they do not manage general collections.** Picker rows commit a selection and may expose per-selection controls such as reasoning effort. General collection management stays in management screens reached from settings, such as `ChatbotPromptSettingsScreen` and the model settings screens. Exception: `VoicePickerPage` in the realtime voice sheet also supports adding and deleting custom voices scoped to the active voice model.
- **Share one picker page.** The realtime voice settings sub-pages embed `VoicePickerPage`; voice model and voice pickers embed `GimiSearchableSheetPage`. Do not grow parallel copies.

## Callers

| Sheet | Location | Initial / max behavior |
|---|---|---|
| Chat model picker | `feature/chat` `ChatModelPickerSheet` | 60 % / 90 % |
| Add to chat | `feature/chat` `ChatAddToChatSheet` | 90 % / 90 %; tool lists additionally capped at 380 dp or 55 % of screen height |
| Permission mode | `feature/chat` `ChatPermissionModeSheet` | 28 % / 60 % |
| Realtime voice sheet | `feature/chat` `RealtimeVoiceScreen` | 90 % settings and picker pages |
| Web citations | `feature/chat` `ChatWebCitations` | `GimiSheet` defaults: 50 % / 90 % |

Not migrated: the assistant surface in `feature/assistant` is a non-focusable `Popup` hosting a capsule/panel that is also used by overlay and lock-screen hosts; it has its own gestures. Voice picking and custom voice management in `feature/modelsettings` uses the full-screen `DefaultVoicePickerRoute`, not a bottom sheet.

## Notes for the next change

- Never allow a sheet to reach full-screen height. Changing `GimiSheetDefaults.MaxHeightFraction` needs a reason and a green `GimiSheetHeightTest`.
- Do not add `Modifier.clickable` to the handle area outside `GimiSheetDragHandle`; the drag gesture lives there.
- Keep scrollable content in the body slot. Use `Column + verticalScroll` for short lists so the sheet hugs content; a bounded `LazyColumn` fills the body. Cap nested scroll containers with `LocalGimiSheetBodyMaxHeight` where the parent gives them unbounded height.
- Preserve the title/body transition pair when adding a page: both are animated with the same `AnimatedContent` spec in existing callers.
- Use `GimiSheetController.hide { }` for work that must happen after the exit animation.

## Related

- [Visual language](visual-language.md) — shared canvas color and corner treatment.
- [UI change review](ui-change-review.md) — how to preview a sheet change before shipping it.
