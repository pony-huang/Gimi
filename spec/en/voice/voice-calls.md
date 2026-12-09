# Voice calls

[简体中文](../../zh/voice/voice-calls.md) · English

Audience: maintainers changing the Chatbot call entry, voice configuration, or call behavior.

## Scope and ownership

The voice page supports three pipelines for the bound Chatbot conversation. Text chat dictation uses `VoiceDictationCoordinator` and feeds the chat composer. The retained Assistant voice backend and its tool bridge are outside the public call controller's Chatbot entry.

| Owner | Responsibility |
|---|---|
| `:feature:chat` | Call entry and permission flow, configuration draft, controls, and captions |
| `:domain:voice` | Configuration inheritance, call and speech contracts, failures |
| `:data:voice` | Session orchestration, audio routing and playback, speech capability registry, process-level call controller and foreground service |
| `:core:audio` | Microphone capture, echo cancellation, VAD, segmentation, PCM utilities |
| `:data:agent` | Chatbot history, call lease, model-session orchestration and retained tool bridge |
| `:data:modelaccess` | Model factories, vendor protocols, speech adapters and probes |
| `:data:modelcatalog` | Service templates and configured model catalog |

## Pipeline selection

| Pipeline | Input → response | Runtime requirements |
|---|---|---|
| Cascaded | Speech recognition → Chatbot text model → synthesis | Recognition and synthesis selections, plus the bound or fallback conversation model |
| Semi-cascaded | Utterance as WAV → audio-capable Chatbot model → synthesis | A compatible conversation model and a valid synthesis selection |
| Native realtime | Echo-cleaned audio (locally gated or continuous) → persistent Realtime model → audio | A valid Realtime selection backed by a registered duplex adapter |

`VoiceGlobalDefaultsPreferences` stores the voice page's pipeline and per-pipeline model selections independently from the chat default model settings (STT/TTS). `VoiceConfigResolver` resolves effective pipeline and models from `VoiceGlobalDefaults`, and resolves voices from per-model memory (`VoiceMemoryRepository`) with fallback to the provider default. Voice selections and custom voice add/delete in the voice sheet apply only to the voice page and never read or overwrite chat TTS defaults.

`InMemoryRealtimeVoiceCallController` builds semi-cascaded sessions with the bound Chatbot model or current assistant-model fallback. The domain configuration still carries a semi-cascaded understanding field. Runtime eligibility additionally checks the conversation model and effective synthesis selection. At startup the controller can fall back to cascade when the preferred pipeline is unavailable. An unsupported in-call switch keeps the active session.

## Provider registration

`VoiceCapabilityRegistry` resolves synthesis by service ID and recognition by service ID and capability. Missing streaming recognition support falls back to one-shot recognition. Realtime candidates require a registered duplex adapter and an eligible catalog selection. OpenAI Realtime (WebSocket) and Qwen Realtime (`Qwen-Omni-Realtime` and `Qwen-Audio-Realtime` over Qianwen AI Platform AOQ / QUIC) implement the native path. Use the adapter declarations and service templates for the current voice lists, endpoint strategies, uplink formats, turn modes, and probe support.

When adding a provider, verify catalog candidates, adapter and capability registration, voice resolution, and connection probing together. Native providers also need config acknowledgment, explicit turn mode (`LOCAL_VAD_MANUAL` vs `SERVER_SEMANTIC`), interrupt handling, and an explicit uplink contract. See [Voice call audio pipeline](voice-call-audio-pipeline.md).

## Chatbot roles

Text and voice share the per-conversation role. Cascade reads it for each reply and appends voice output rules. Native realtime reads it on connection and can send an instruction-only update when new input arrives. Updating the role preserves the conversation history.

## Related specifications

- For capture, segmentation, turn processing, and transcript semantics, read [Voice call audio pipeline](voice-call-audio-pipeline.md).
- For permission, navigation, routing, teardown, and reconnect behavior, read [Voice call session lifecycle](voice-call-session-lifecycle.md).
- For automated coverage and hardware checks, read [Voice call verification](voice-call-verification.md).
