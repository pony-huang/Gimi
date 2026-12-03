# Execution environments

[简体中文](../../zh/environment/environments.md) · English

Audience: agents and developers changing Gimi's on-device or hosted execution.

| Change | Read first |
|---|---|
| Companion installation, update, terminal, environment variables, managed jobs, local files or Skills | [Local environment](local-environment.md) |
| E2B credentials, endpoint or template selection, remote operations, session reuse or expiry | [Sandbox environment](sandbox-environment.md) |
| Tool availability, on-demand discovery, catalog visibility or agent caching | [Agent execution](../agent/agent-execution.md#agent-assembly), then the relevant environment spec |

## Choose the execution boundary

| | Local environment | Sandbox environment |
|---|---|---|
| Where work runs | On-device Debian in an Android companion with its own UID | Provider-hosted E2B instance |
| What scopes conversation state | Persistent workspace keyed by user and conversation, with shared runtime state | Instance keyed by user and conversation, with a process-local handle and remote idle expiry |
| What makes tools available | Enabled and usable companion | Enabled and locally valid E2B configuration |
| How files cross the boundary | Explicit App document import and publication, plus the system document picker | Remote operations through the sandbox repository, with a dedicated Skill archive import |

Each environment has its own enablement, configuration and failure path. Agent integration uses the owning domain interfaces. Keep execution and storage in the owning implementation when adjusting tool availability or UI.

For verification, start with the change table in the owning spec and apply the [validation matrix](../testing/testing.md#default-validation).
