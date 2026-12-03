# Repository Guidelines

## Load context for the task

Identify the owning module and the behavior, contract, or workflow the task touches. Before making changes, use the matching triggers below to find the relevant constraints. For questions or reviews, use the same triggers when the answer depends on those constraints.

Start with the linked section or the document's headings. Read the sections that govern the task and follow required references. Expand the reading scope when the work crosses another boundary. Keep unrelated specs out of context. Verify implementation claims against the source.

## Module ownership

Use [settings.gradle.kts](settings.gradle.kts) for the current module list and [libs.versions.toml](gradle/libs.versions.toml) for dependency versions.

| Owner | Responsibility |
|---|---|
| `:app` | Startup, top-level navigation, Android services, and cross-capability composition |
| `:feature:<capability>` | Routes, screens, UI contracts, ViewModels, and feature components |
| `:domain:<capability>` | Business models, repository interfaces, and reusable rules or workflows |
| `:data:<capability>` | Repository implementations, persistence, network, Android gateways, and SDK adapters |
| `:core:*` | Narrow, stable infrastructure or business-agnostic UI with at least two real consumers |
| `:environment-runtime` | Independent-UID companion APK bundled in the app's assets. Other modules consume the APK through packaging and must not declare it as a runtime dependency. |

Place code by capability ownership even when legacy packages suggest another location. If no capability owns it, create a focused slice. Keep Android, persistence, SDK, and network details behind data/core boundaries.

## Mandatory boundaries

- `:app` composes feature, data, domain, and core. Feature and data use domain contracts and declare their own direct dependencies. Features may use `:core:designsystem` and explicitly documented business-agnostic core dependencies. Features cannot depend on sibling features or app.
- Domain uses Kotlin, coroutines, and explicitly shared domain contracts. Domain, data, and core cannot depend on feature or app. The companion runtime composition root uses core and domain only.
- ViewModels depend on use cases or domain interfaces. Use cases own branching business rules, cross-repository operations, reusable workflows, or necessary contract boundaries. Prefer constructor injection and Hilt, with repository bindings in the owning data module.
- Resolve graph conflicts through contracts. Document dependency exceptions with an owner and removal condition. Keep them aligned with [the architecture check](.github/scripts/check_architecture.py).
- The ADK seam from `:data:agent` to `:data:modelaccess` admits only `DefaultAgentLLMModelFactory` (called solely by `AgentModelRuntime`), `VendorLocalToolBinder`, `VoiceLiveModelFactory`, and `RealtimeManualInputSink`. Use `:domain:modelaccess` or `:domain:voice` for all other contracts. Owner is the architecture check. Remove the exception when domain can represent the seam or orchestration stops using ADK.
- Design-system exceptions are the provider icon and drawables used by chat and model settings, and the shared `VoicePickerPage` and voice picker presentation helpers with their strings and `:domain:voice` dependency. The design system owns these shared presentations. Remove the voice dependency exception if the shared picker stops taking domain types, and retire the shared placements if their cross-feature use ends.

## Working rules

- Use idiomatic Kotlin with four-space indentation, nearby trailing-comma style, and organized imports. Add concise Chinese comments for complex invariants and lifecycle timing. Add KDoc to each Kotlin `data class` and `data object` describing its responsibility, what its data represents, and any non-obvious properties. Let coroutine cancellation propagate and catch recoverable exceptions at the owning boundary.
- Keep refactors within one capability and preserve behavior. Keep commits independently compilable and revertible. Use `git mv`, inspect `git diff --find-renames --summary`, and remove empty legacy package directories. Move-only commits change paths, packages, imports, and necessary visibility. Local-data recreation is allowed. Remove obsolete formats, APIs, and adapters unless compatibility is explicitly requested.
- Keep scratch files and caches in ignored `temp/` or an existing ignored cache directory. Worktrees can share `temp/` through a symlink. When removing a worktree, unlink only the link to preserve the shared target.
- Keep credentials in ignored `local.properties` or environment variables. Revoke exposed credentials. Filter build and IDE logs to task progress and diagnostics before displaying them. Redact credentials and omit environment dumps. Exclude secrets, generated output, caches, reports, and IDE state from commits. Leave untracked `app/release/` APKs alone unless explicitly requested.
- For requested commits, use an imperative `<type>[optional scope][!]: <description>` subject under 72 characters. Mark breaking changes with `!` or a `BREAKING CHANGE:` footer. Separate the body or footer from the subject with a blank line. Review staged paths, run `git diff --cached --check`, and confirm module boundaries. PRs cover user-visible changes, checks, relevant issue or OpenSpec change, and Compose screenshots where applicable.

## Run and test

Run these commands from the repository root in Windows PowerShell.

| Task | Command |
|---|---|
| Compile the debug app and its dependencies | `.\gradlew.bat app:compileDebugKotlin` |
| Run JVM tests in a feature or Android data module | `.\gradlew.bat :feature:<name>:testDebugUnitTest` or `.\gradlew.bat :data:<name>:testDebugUnitTest` |
| Run JVM tests in a Kotlin domain module | `.\gradlew.bat :domain:<name>:test` |
| Run app JVM tests | `.\gradlew.bat app:testDebugUnitTest` |
| Build debug APKs | `.\gradlew.bat app:assembleDebug` |
| Run instrumentation tests on a connected device or emulator | `.\gradlew.bat connectedDebugAndroidTest` |
| Run the Gradle verification lifecycle | `.\gradlew.bat check` |

To launch the app, run the `app` debug configuration in Android Studio, or build the debug APK and deploy it from PowerShell. Use `adb devices -l` to select a connected device and set `$serial` to its current serial. For an ARM64 device, run:

```powershell
.\gradlew.bat app:assembleDebug
android run --device "$serial" --apks=app\build\outputs\apk\debug\app-arm64-v8a-debug.apk
```

## Verification

- For documentation, comment, copy, or prompt-only edits, review the diff and run `git diff --check`. Changes to logic, structured contracts, resource wiring, or UI behavior also require the applicable checks from the testing spec.
- For code changes, run `git diff --check` and compile affected modules. For business behavior changes, run focused tests in the owning layer. For DI or generated wiring, resource wiring, manifests, build configuration, packaging, or deployment, finish required focused tests before assembling the debug APK. Use the [validation matrix](spec/en/testing/testing.md#default-validation) to select checks. Read [test and fixture rules](spec/en/testing/testing.md#test-value-and-retention) when writing or evaluating tests, [failure patterns](spec/en/testing/testing.md#recurring-failure-patterns) when diagnosing cross-platform failures, and [integration boundaries](spec/en/testing/testing.md#http-and-paid-integration-boundaries) when changing HTTP or paid integrations.
- For deployment or device checks, use [Android tooling and device verification](spec/en/testing/android-device.md). For startup or first-screen changes, use the [baseline profile procedure](spec/en/testing/testing.md#device-level-checks-and-baseline-profiles).

## Specifications by task

Long-lived specs have matching paths under `spec/en/` and `spec/zh/`. Open with a language link and audience, keep both versions in sync, and omit review dates. Add a trigger in the existing area spec for new subtopics. Add a row here for a new area. Read English by default.

| Read before | Specification |
|---|---|
| Implementing Compose routes or screens, changing screen state or effects, or editing user-facing strings or insets | [Screen implementation](spec/en/ui/screen-implementation.md) |
| Discussing model configuration terminology, changing model service configuration, adding a vendor template/provider tool/speech adapter, or touching the instance storage format | [Model services](spec/en/modelcatalog/model-services.md) |
| Changing visible UI, interaction, or motion, including deciding whether a draft is required | [UI change review](spec/en/ui/ui-change-review.md) |
| Choosing Gimi UI colors, typography, shapes, or brand assets, or creating Gimi-branded visuals | [Gimi visual language](spec/en/ui/visual-language.md) |
| Changing sheet height, gestures, or slots; adding or restyling entries inside a picker sheet; opening sub-lists or picker pages from a sheet | [Sheet UI](spec/en/ui/sheet-ui.md) |
| Adding an `AgentContribution`, changing run lifecycle, confirmation, event pipeline, or cache-key behavior | [Agent business execution](spec/en/agent/agent-execution.md) |
| Changing local runtime installation, updates, execution or file exchange, or changing E2B sandbox configuration, session lifecycle or tools | [Execution environments](spec/en/environment/environments.md) |
| Changing the `generate_a2ui` chain, protocol validation, chat catalog components, or upgrading a2ui artifacts | [A2UI business execution](spec/en/a2ui/a2ui-execution.md) |
| Adding or changing app function tools exposed to the agent | [AppFunctions](spec/en/appfunctions/appfunctions.md) |
| Changing voice call code or tests, or choosing voice device checks. Start with the overview, then follow the applicable specification. | [Voice calls](spec/en/voice/voice-calls.md) |
| Adding a plugin or changing an existing plugin's integration, tools, or supported platforms | [Plugins](spec/en/plugin/plugins.md) |
| Changing CI/CD or release wiring, handling version PRs or releases, or resolving module boundary violations | [Releasing](spec/en/releasing/releasing.md) |
