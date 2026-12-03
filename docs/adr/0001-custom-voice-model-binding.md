# 0001. Custom Voice Bound to Vendor and Model

Date: 2026-12-02

## Status

Accepted

## Context

Previously, `DefaultModelSettingsScreen` used `VoicePickerDialog` to select a built-in voice or type a one-off custom voice string. Users could not search, manage, or reuse custom voices, and the dialog was cramped for list management.

## Decision

1. Replace `VoicePickerDialog` in `DefaultModelSettingsScreen` with a dedicated full-screen route in `:feature:modelsettings` supporting search, adding, and deleting custom voices.
2. Persist custom voices in `:domain:voice` / `:data:voice` bound to **Vendor + Model** (`providerId` + `modelId`), allowing reuse across settings and voice calls.
3. Allow deleting any custom voice, including the currently selected one; when the currently selected custom voice is deleted, the default voice setting automatically falls back to the built-in default.
4. Remove the quick voice entry from the first-level sheet menu in `RealtimeVoiceScreen`, keeping only Voice Settings.

## Consequences

- `VoicePickerDialog` in `:core:designsystem` is removed as dead code.
- Custom voices are no longer ephemeral strings; they have a dedicated lifecycle and storage boundary in `:domain:voice` and `:data:voice`.
