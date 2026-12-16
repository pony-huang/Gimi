# Voice call session lifecycle

[简体中文](../../zh/voice/voice-call-session-lifecycle.md) · English

Audience: maintainers of call navigation, session state, Android routing, and cleanup. See [Voice calls](voice-calls.md) for configuration and ownership.

## Entry, foreground, and exit

`RealtimeVoiceRoute` requests recording permission before starting. The singleton call controller owns the session across UI recreation and backgrounding. The microphone foreground service promotes itself on start commands, exposes return, mute, and end actions, and uses `START_NOT_STICKY`. The process owns the call state.

The page's hang-up returns the voice page to idle and keeps the draft. While a call is active or cleaning up, the return-to-chat control is disabled; system back collapses composer editing first when open and otherwise prompts the user to end the call before leaving. Once idle, system back and the return-to-chat control honor draft-discard handling and dismiss the voice page. End and switch operations serialize cleanup before another session takes ownership. A pipeline switch calls `finishPendingTurn()` first. A persistence failure blocks the switch.

## State and routing

Listening can continue while the phase is `Speaking`. Cascade playback can alternate between `Thinking` and `Speaking` as segments play. Keep three independent guards: `inputRevision` for stale recognition, state `revision` for stale turn results, and the player's generation for stale audio writes.

`VoiceAudioRoutingController` selects from Android communication devices. Preserve first-seen order and explicit choices while the selected endpoint is available. Refresh again after device changes to discover late Bluetooth endpoints. A rejected or disconnected route clears the affected preference and emits a new routing notice. Route changes reset DSP off the main thread. Closing restores the previous routing and audio mode. Verify the actual Bluetooth microphone and output on hardware.

## Failure, retry, and close

A session failure stops recording and restores audio routing. User retry rebuilds capture and DSP. Native transport recovery is separate: `NativeRealtimeDuplexSession` reconnects with bounded backoff, reloads conversation history, and reports readiness again. Classified handshake and backend failures exit without transport reconnect. Reconnect creates a new provider connection.

Keep cancellation propagating and run close in a non-cancellable context. The close path stops playback, unblocks and joins recorder work, cancels turn jobs, closes the native connection when present, releases DSP and closes the cascade backend when present, and restores audio ownership. Stop the blocking recorder read before release. Keep concurrent close callers waiting for the same teardown. See [Voice call verification](voice-call-verification.md) for scenario coverage.
