# Domain Glossary

## Voice

### Built-in Voice (内置音色)
A predefined voice provided by a model vendor or pipeline. It cannot be edited or deleted by the user.

### Custom Voice (自定义音色)
A user-defined voice entry bound to a specific **Vendor + Model** (`providerId` + `modelId`) and voice capability (e.g., TTS or Realtime). It consists of a required `voiceId` and an optional `displayName` (which defaults to `voiceId` when omitted), and can be added or deleted by the user.

### Default Voice Setting (默认音色配置)
The selected voice for a specific capability in Default Model Settings. If a selected Custom Voice is deleted, the Default Voice Setting automatically falls back to the built-in/system default.
