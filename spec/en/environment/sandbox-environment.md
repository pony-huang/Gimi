# Sandbox environment

[简体中文](../../zh/environment/sandbox-environment.md) · English

Audience: agents and developers changing hosted E2B execution or its settings and Agent integration.

| Change | Read first | Verify |
|---|---|---|
| Enablement, connection, credentials, variables or template picker | [SandboxConfiguration](../../../domain/sandbox/src/main/kotlin/github/ponyhuang/gimi/domain/sandbox/SandboxConfiguration.kt), [SandboxSettingsViewModel](../../../feature/sandbox/src/main/java/github/ponyhuang/gimi/feature/sandbox/SandboxSettingsViewModel.kt), [SecureSandboxSettingsRepository](../../../data/sandbox/src/main/java/github/ponyhuang/gimi/data/sandbox/SecureSandboxSettingsRepository.kt) | Domain validation, settings persistence and ViewModel tests |
| Session identity, expiry, cancellation or settings changes during work | [SessionSandboxExecutionRepository](../../../data/sandbox/src/main/java/github/ponyhuang/gimi/data/sandbox/SessionSandboxExecutionRepository.kt) | Session repository tests with a fake gateway |
| Provider routing, output mapping, preview URL or Agent tools | [SdkSandboxGateway](../../../data/sandbox/src/main/java/github/ponyhuang/gimi/data/sandbox/SdkSandboxGateway.kt), [SandboxToolContribution](../../../data/agent/src/main/java/github/ponyhuang/gimi/data/agent/contribution/SandboxToolContribution.kt), [E2B SDK](../../../sdk/e2b/README.md) | Gateway, Agent contribution and tool result tests |

## Settings and ownership

`:feature:sandbox` owns the settings draft and template picker. `:domain:sandbox` owns connection validation and operation contracts. `:data:sandbox` persists settings, adapts the SDK and owns session state. `:data:agent` exposes the tools through the domain repositories.

Enablement is saved independently of the connection draft. Readiness requires enablement and domain validation. Provider connectivity, credentials accepted by E2B and account limits are checked by remote operations. The management API URL and optional execution proxy have distinct roles. The proxy routes command, file and interpreter operations. The management key belongs to authenticated management requests. Keep it out of model responses and remote process environment variables. Persist settings through the secure repository and use its revision for Agent cache invalidation.

The `sandbox` contribution gates resident tools, on-demand discovery and catalog exposure on readiness. The execution repository rechecks enablement and configuration. Skill archive import is exposed when the local Skill library is available.

## How remote execution works

`Agent tool → session repository → E2B Kotlin SDK → remote shell, files or interpreter`

The management API creates an instance from a template with an idle timeout and environment variables. Its response supplies the sandbox ID, routing domain and instance access token. E2B's hosted service runs each sandbox in a Firecracker microVM with its own Linux kernel. Virtualization is a property of the hosted provider. Gimi interacts with the configured endpoint through the SDK. [E2BClient](../../../sdk/e2b/src/main/kotlin/dev/e2b/sdk/E2BClient.kt) · [E2B isolation architecture](https://e2b.dev/security)

Once the instance exists, the SDK sends commands to its `envd` process service and streams output and exit events back. File operations use the instance file interface, and code uses a separate interpreter endpoint. The optional execution proxy can route all three kinds of traffic. Creation, timeout updates and remote shutdown use the management API. [Commands](../../../sdk/e2b/src/main/kotlin/dev/e2b/sdk/Commands.kt) · [Transport](../../../sdk/e2b/src/main/kotlin/dev/e2b/sdk/Transport.kt)

## Session and failure semantics

- A persistent user and conversation key selects the instance. The repository creates it on the first operation and serializes operations on the same instance. The handle registry lives in the App process.
- The repository refreshes the idle deadline around operations and maintains a heartbeat during an active operation. A background command can outlive its tool call and remains subject to instance expiry.
- If a known instance has stopped or expired, the repository creates a replacement and reports the environment reset. Consumers must treat files and process IDs from the previous instance as stale.
- Disabling the sandbox or changing the active connection invalidates affected instances, cancels their requests and attempts remote shutdown. Cancellation propagates after best-effort cleanup. A settings change during execution may leave effects, so automatic replay is unsafe.
- Distinguish operation transport failures from command exit status or interpreter errors. Preserve partial output and reset information when translating repository results. A returned preview URL identifies a route. Readiness depends on the process serving that route.

Use the [validation matrix](../testing/testing.md#default-validation) and [paid integration rules](../testing/testing.md#http-and-paid-integration-boundaries) when selecting checks.
