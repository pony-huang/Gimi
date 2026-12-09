# Voice call audio pipeline

[简体中文](../../zh/voice/voice-call-audio-pipeline.md) · English

Audience: maintainers of capture, turn detection, speech adapters, playback, and conversation history. See [Voice calls](voice-calls.md) for configuration.

## Flow diagram for the three call paths

```mermaid
flowchart TD
    Capture["Capture: mono PCM16 at 16 kHz"]
    AEC["Hardware AEC when enabled, otherwise software AEC"]
    Mute{"Muted or input paused?"}
    Skip["Skip VAD for this block"]
    VAD["Silero VAD and playback echo guard"]
    Segment["Local segmenter: confirmed onset and end"]
    Stop["Stop current local playback on confirmed onset"]
    Gate{"Whole-utterance commit gate"}
    Drop["Drop segment and return to listening"]
    ASR["Cascade: ASR final text"]
    WAV["Semi-cascade: WAV attachment"]
    TTS["Chatbot model → sentence TTS"]
    Uplink["Per-frame uplink gate → audio and pre-roll"]
    Queue["Single ordered native queue"]
    Provider["Provider response audio"]
    Player["AudioTrack: mono PCM16 at 24 kHz"]
    Capture --> AEC --> Mute
    Mute -->|Yes| Skip
    Mute -->|No| VAD
    VAD --> Segment
    VAD -->|Native only| Uplink --> Queue
    Segment -->|Onset| Stop
    Segment -->|Onset: native interrupt command| Queue
    Segment -->|End: native commit command| Queue
    Segment -->|End: cascade or semi-cascade| Gate
    Gate -->|Rejected| Drop
    Gate -->|Accepted: cascade| ASR --> TTS
    Gate -->|Accepted: semi-cascade| WAV --> TTS
    Queue -->|Send in queue order, then request response on commit| Provider --> Player
    TTS --> Player
    Player -.->|Clocked playback reference| AEC
    Player -.->|Playback state and acoustic tail| VAD
```

The native uplink gate and segmenter consume VAD results in parallel. Audio and pre-roll can enter the queue before onset is confirmed. At local utterance end, the segmenter queues the commit command behind previously queued audio.

## Mute, input pause, and noise suppression

- **Mute** keeps capture, echo processing, and current playback running. It zeroes the displayed input level, skips VAD, invalidates in-flight recognition and resets detector, segmenter and noise floor. Local speech cannot interrupt playback while muted. Mute has no explicit native queue or provider-buffer clear, so already queued audio may still drain.
- **Input pause** is used while editing the call composer. It also cancels the uplink drain, clears the local native queue and pre-roll, and closes the uplink gate. These are local operations. Resuming starts with fresh detector and segmentation state.
- **Noise suppression** is a separate, optional Android capture effect on the communication recording session, enabled when available. AEC reduces playback leakage. The VAD echo guard controls speech decisions during playback and room reverberation. Each operates at its own stage.

## PCM formats, clocks, and playback

| Boundary | Audio contract |
|---|---|
| Capture to DSP | Signed little-endian PCM16, mono, 16 kHz. Two bytes per sample. Recorder blocks depend on the device. |
| Software AEC | 160 microphone samples per 10 ms frame, paired with 240 reference samples at 24 kHz. Queries playback 20 ms earlier than the microphone frame's first sample. |
| DSP to VAD | Silero assembles 512 samples per 32 ms frame. AEC and VAD keep independent frame boundaries. |
| Model input | Cascade passes a PCM utterance to the recognizer for provider framing. Semi-cascade wraps 16 kHz PCM in a WAV attachment. Native Qwen pushes 16 kHz PCM into the external AOQ Opus uplink track, and native OpenAI resamples it to 24 kHz before WebSocket encoding. |
| Playback | All three call paths feed signed little-endian 24 kHz mono PCM16 to the streaming AudioTrack. Provider framing is removed upstream. |

`VoiceAudioRecorder` derives the first sample time from the monotonic AudioRecord timestamp and sample position. If the timestamp is unavailable, it estimates from the monotonic clock minus the read duration. `RealtimePcmPlayer` anchors the reference to the AudioTrack timestamp, with playback-head position and monotonic time as fallback. The capture timestamp locates the playback reference for echo cancellation. Network arrival times do not provide this alignment.

The playback reference retains a bounded PCM history for at most two tracks, including the previous sentence's played audio. On stop it truncates at the playback head so queued but unheard samples are excluded from the echo reference. The echo guard remains active through the acoustic tail even when the playback reference becomes quiet. Route changes reset the acoustic processing state so the new route can converge.

Playback carries a trailing byte across chunk boundaries. An incomplete final sample or empty audio fails playback. Writes are serial and non-blocking, with a generation check before writing and while waiting for drain. Stop advances the generation, pauses the track and flushes its queue. Successful playback waits until the AudioTrack head reaches the written frame count, calculated as bytes divided by two for mono PCM16. Changes to sample rates or channel count must preserve the player, AEC reference and playback-receipt geometry.

## VAD framing, echo guard, and turn boundaries

- **Framing.** The recorder emits device-sized blocks. `SileroVoiceActivityDetector` accumulates 16 kHz mono PCM16 into 512-sample frames (32 ms, 1024 bytes) and produces one probability per frame. Keep the detector's context and recurrent state across frames, and build the input tensor from the current frame each time. Capture uses either enabled hardware AEC or software AEC as a fallback. Both paths supply a playback reference level for the echo guard. Capture timestamps follow the audio clock and playback references follow the playback clock.
- **Echo guard.** All three paths use the gated probability. `PlaybackEchoGuard` starts an 800 ms convergence window at the first playback after reset and keeps gating through playback and a 400 ms tail. It combines a microphone-derived echo floor with the playback reference. A reference level of zero alone cannot disarm it. After convergence, near-end speech needs five consecutive qualifying frames with probability ≥ 0.85 and sufficient level; the latch releases below 0.5. Suppressed frames keep their PCM and can enter pre-roll, with probability set to zero. Muting and pausing input skip the detector while capture and AEC continue.
- **Segmentation.** `VoiceActivitySegmenter` opens after six consecutive frames at ≥ 0.75 (192 ms), with up to 12 pre-roll frames (384 ms). It emits the segment after 22 consecutive frames below 0.35 (704 ms) or at the 30 s PCM cap, including the captured tail or pre-roll. A long utterance can therefore split into turns. Speech onset stops playback before the completed segment is known.
- **Cascade commit gate.** Both cascaded paths require a peak probability ≥ 0.90, at least six frames at ≥ 0.80, and a ratio of those frames to frames at ≥ 0.35 of at least 50%. With an established noise floor, the peak level must exceed it by at least 0.12 on the normalized level scale. Using only voiced frames in the denominator keeps the fixed silence tail from biasing against short replies. `AmbientNoiseFloorTracker` uses the raw probability and excludes playback and tail frames, so echo clamped by the guard cannot be learned as silence.
- **Native uplink policy (`RealtimeTurnMode`).** Native providers declare either `LOCAL_VAD_MANUAL` (OpenAI) or `SERVER_SEMANTIC` (Qwen AOQ):
  - In `LOCAL_VAD_MANUAL`, a frame at ≥ 0.75 opens uplink and flushes up to 12 preceding frames **before** the six-frame segment onset is confirmed; below-threshold frames close the gate and become pre-roll, and the local segmenter enqueues turn commit at utterance end.
  - In `SERVER_SEMANTIC`, echo-cleaned 16 kHz frames stream continuously while unmuted and not input-paused, except during playback or the 400 ms acoustic tail when `PlaybackEchoGuard` clamps an echo-dominated frame to `0` — those frames are replaced with equal-length zero-filled PCM16 so leaked speaker echo cannot self-interrupt server VAD while near-end barge-in passes immediately. Local segment onset still stops local playback and triggers provider cancellation, while turn boundaries are committed by server semantic VAD (`semantic_vad` for `Qwen-Omni-Realtime`, `smart_turn_v2` for `Qwen-Audio-Realtime`).

Nearby speech can satisfy these gates. Tune against quiet barge-in, short words, nearby speech and speaker echo together. Keep the values above synchronized with the constants in `core:audio` and `DefaultRealtimeVoiceRepository` when changing the pipeline.

## Cascaded turn

1. The segment commit gate runs before any recognition request. Recognition receives the completed PCM utterance. An adapter can transmit chunks and produce partial results, while the turn input stays a complete utterance.
2. The repository enters `Transcribing`. Partials update the displayed transcription. After the recognition flow ends, the last final is trimmed. A blank result returns to `Listening` without creating a generation or a history entry.
3. A usable final waits for the prior reply to unwind, then enters `Thinking` with a new turn revision. The Chatbot backend saves the user turn before generation and appends it to the model history as the last item. It reads the role for that turn and exposes an empty tool surface.
4. The text model streams its reply to sentence synthesis. Audio segments play serially, and playback receipts record fully played sentences. On interruption, the revision guards discard stale ASR, generation and playback events.

Both cascade paths prefer session synthesis when registered and otherwise use one-shot synthesis per sentence. For MiniMax bidirectional synthesis, send protocol cancellation before closing an interrupted session. The player uses the device playback head to confirm completion. Keep sample rates and frame units aligned between playback references and AEC.

## Semi-cascaded turn

1. Capture, barge-in, segmentation and the segment commit gate follow the same rules as cascade.
2. A passing segment is encoded as 16 kHz mono `audio/wav`. The repository enters `Thinking` with an audio attachment and an empty input text field. There is no separate `Transcribing` phase or ASR model request.
3. The audio attachment is persisted and passed as the last user turn to `SemiCascadedVoiceModel`. The audio-capable model emits text, which is synthesized through the selected TTS adapter. Manual input also enters this model path. MiMo uses Chat Completions with a data URI for WAV, retaining the selected connection's host and key. An Anthropic-style MiMo base ending in `/anthropic` is mapped to `/v1`.
4. Playback, interruption and conversation persistence use the same receipts as cascade. Test attachment history as well as the generated reply when changing this path.

## Native realtime turn

1. `NativeRealtimeDuplexSession` keeps a provider connection across turns. Each adapter waits for `session.updated` before sending buffered audio. The adapter declaration sets uplink format and turn mode: OpenAI uses `LOCAL_VAD_MANUAL` with 24 kHz resampled PCM16 over WebSocket; Qwen allocates a one-time `moq` ticket from Qianwen AI Platform (`/api/v1/webrtc/realtime`), acquires the process-wide singleton `AoqClientEngine` lease in external capture/playout mode (`isExternal = true`), and uses `SERVER_SEMANTIC` with 16 kHz Opus uplink and 24 kHz Opus downlink. The app retains full ownership of `VoiceAudioRecorder`, AEC, `VoiceAudioRoutingController`, and `RealtimePcmPlayer` (24 kHz mono PCM16).
2. The repository copies reusable VAD buffers into a bounded queue processed by a single consumer. Confirmed local onset enqueues an interrupt and stops local playback. In `LOCAL_VAD_MANUAL`, local utterance end closes the uplink gate, clears pre-roll, and queues `input_audio_buffer.commit` + `response.create`. In `SERVER_SEMANTIC`, local utterance end skips local commit and lets server semantic VAD emit `input_audio_buffer.committed` and `response.created`.
3. Provider transcription events update captions (Qwen concatenates confirmed `text` + tentative `stash` for live user captions). Turn commit enters `Thinking`, audio enters `Speaking`, and turn completion waits for local playback to finish. The response watchdog can release a stalled `Thinking` state. OpenAI truncates interrupted assistant audio history; Qwen flushes the AOQ SDK playback buffer (`interruptAudioPlayer`) and suppresses residual audio with a silent window until the next `response.created`.
4. Reconnect allocates a fresh ticket / connection, reloads history and resets displayed reply state. Finalized transcripts are the native persistence unit. A disconnect can save finalized user speech while dropping an unfinished assistant reply.

## History and manual input

`ChatbotConversationWriter` binds to the Chatbot partition and takes a conversation lease. Cascade paths restore history and persist user input and played sentences. Ongoing barge-in keeps fully played sentences. Hang-up can save the active reply's generated text. Native Realtime persists finalized transcripts. Both native adapters can restore supported conversation items on connection, and the duplex session rereads history on reconnect. A disconnect can commit the finalized user side without saving the unfinished assistant answer.

Manual text and attachments use the conversation-model path for cascade calls. Native input depends on the adapter's manual-message sink. OpenAI supports text and images in one user item and explicitly requests a response. Qwen supports manual text across all Realtime models and JPEG image attachments (`<= 1080p`, `<= 190 KB` raw / `<= 256 KB` Base64 via `input_image_buffer.append`) on `Qwen-Omni-Realtime` models (`Qwen-Audio-Realtime` rejects images and preserves the draft). Preparation and capability checks precede interruption. Native manual messages are unavailable during reconnect and rejected submissions retain the draft.

The commit gate rejects marginal segments based on their VAD profile and level relative to ambient noise. Nearby speech can still open a turn. Changes to echo suppression, speech onset, or the commit gate require the hardware scenarios in [Voice call verification](voice-call-verification.md).
