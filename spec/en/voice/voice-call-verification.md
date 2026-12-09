# Voice call verification

[简体中文](../../zh/voice/voice-call-verification.md) · English

Audience: maintainers validating voice call, adapter, and Android audio changes. Use the repository [validation matrix](../testing/testing.md#default-validation) to select checks.

## Automated coverage

| When changing | Start with |
|---|---|
| Segmentation, echo gating, and conversion | `:core:audio` — `VoiceActivitySegmenterTest`, `PlaybackEchoGuardTest`, `AmbientNoiseFloorTrackerTest`, `UtteranceCommitGateTest`, `Pcm16ResamplerTest` |
| Configuration inheritance and apply | `:domain:voice` — `VoiceConfigResolverTest`, `ApplyVoiceConfigUseCaseTest`; `:data:voice` — `DefaultVoiceConfigLookupTest`, `VoiceMemoryPreferencesTest`, `VoiceOverridePreferencesTest` |
| Call ownership, device selection, and teardown | `:data:voice` — `InMemoryRealtimeVoiceCallControllerTest`, `VoiceSessionLifecycleTest`, `VoiceAudioDeviceSelectionTest`, `VoiceAudioRoutingControllerTest`, `RealtimeVoiceCallNotificationContentTest`, `UplinkFrameQueueTest`, `RealtimeUplinkPolicyTest` |
| Provider wire format and model dispatch | `:data:modelaccess` — `OpenAiRealtimeProtocolTest`, `QwenRealtimeProtocolTest`, `QwenRealtimeModelTest`, `QwenAoqTicketAndCoordinatorTest`, `VoiceLiveModelFactoryTest`, `SemiCascadedVoiceModelTest`, `SemiCascadedMiMoRoutingTest`, and the changed provider's speech adapter tests |
| History, duplex orchestration, and retained tool rounds | `:data:agent` — `AdkVoiceAudioBackendTest`, `ChatbotConversationWriterTest`, `RealtimeChatbotTranscriptTest`, `NativeRealtimeDuplexSessionTest`, `RealtimeToolRoundRunnerTest` |
| UI state and dictation | `:feature:chat` — `RealtimeVoiceViewModelTest`, `VoiceDictationCoordinatorTest`; `:feature:modelsettings` — `DefaultModelSettingsRealtimeTest` for global model eligibility |

The helper and protocol tests cover isolated contracts. Actual microphone capture, AEC convergence, local barge-in, audio output, and route restoration need the integrated device path.

## VAD regression scenarios

| Input or event | Expected behavior |
|---|---|
| Fewer than six consecutive onset frames | No local barge-in or turn commit. Native realtime can already have sent audio and pre-roll. |
| Brief, clear phrase followed by silence | The 22-frame tail closes the turn. Cascade and semi-cascade measure the high-confidence ratio over voiced frames. |
| Low-confidence or low-level segment | Cascade and semi-cascade skip the provider request. Native `LOCAL_VAD_MANUAL` commits at the local boundary using its separately gated audio queue; native `SERVER_SEMANTIC` leaves semantic turn validation to server VAD while zero-filling echo-clamped frames during playback and tail risk. |
| Playback reference drops to zero, or playback just ended | The echo guard stays active during playback and the acoustic tail. Confirm genuine near-end speech can still interrupt outside convergence. |
| Old recognition or playback finishes after barge-in | The next turn keeps its own captions and audio. For native realtime, verify queued audio precedes commit and commit precedes response creation. |

Use the core VAD and echo tests for threshold and frame cases, and the provider protocol tests for commit ordering. Verify the combined capture-to-playback behavior on a physical device across all three paths.

## Physical device checks

Use the project's [Android device procedure](../testing/android-device.md). Record the pipeline, provider, model, device and Android version, and audio route for each relevant scenario.

- Start, speak, hear a reply, and hang up on each affected pipeline. Verify user input and replies in the bound Chatbot history. For an interrupted reply, check the appropriate persistence rule in the [audio pipeline specification](voice-call-audio-pipeline.md).
- During output, speak to interrupt, then mute and repeat. Check that ordinary room echo and the tail after playback do not trigger a new turn. Test short speech and nearby chatter.
- While the assistant is speaking, mute, speak, and unmute. Confirm playback continues, the input level falls to zero, and a new utterance can interrupt after unmute. For native realtime, also distinguish audio queued before mute from new input after mute. Repeat with input pause while editing the composer.
- Exercise hardware AEC and the software fallback on available devices. During a route change and after a loud reply, verify recovery, echo rejection and near-end interruption. Check PCM adapter output and playback reference separately, including byte pairs split across network chunks and an incomplete final sample.
- Switch among available speaker, wired, and Bluetooth routes during capture and playback. Disconnect the active accessory, check the fallback and notice, then hang up and verify restoration.
- Background the app during a call, use the notification's return and mute actions, and end from the notification. For navigation or composer changes, exercise in-page hang-up, back to chat, and a draft with an attachment.
- For native realtime, lose and restore transport, speak after reconnect, and inspect restored context and the next turn. Exercise supported manual input and confirm that rejected input remains editable.
