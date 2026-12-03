# Local environment

[简体中文](../../zh/environment/local-environment.md) · English

Audience: agents and developers changing the on-device Debian runtime or its App and Agent integrations.

| Change | Read first | Verify |
|---|---|---|
| Companion availability, install, update or recovery | [EnvironmentRepository](../../../domain/environment/src/main/kotlin/github/ponyhuang/gimi/domain/environment/EnvironmentRepository.kt), [PrepareRuntimeUpdateUseCase](../../../domain/environment/src/main/kotlin/github/ponyhuang/gimi/domain/environment/PrepareRuntimeUpdateUseCase.kt), [EnvironmentViewModel](../../../feature/environment/src/main/java/github/ponyhuang/gimi/feature/environment/EnvironmentViewModel.kt), [App packaging](../../../app/build.gradle.kts) | Status and update tests. For packaging or installer changes, also assemble and check the install or update flow on device. |
| Commands, job lifetime, output, input or terminal | [EnvironmentToolContribution](../../../data/agent/src/main/java/github/ponyhuang/gimi/data/agent/contribution/EnvironmentToolContribution.kt), [CompanionEnvironmentRepository](../../../data/environment/src/main/java/github/ponyhuang/gimi/data/environment/CompanionEnvironmentRepository.kt), [RuntimeEngine](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeEngine.kt) | Agent and runtime job tests. Use the managed-job device test for real process and service behavior. |
| Document exchange or Skill preparation | [EnvironmentFileBridge](../../../domain/environment/src/main/kotlin/github/ponyhuang/gimi/domain/environment/EnvironmentFileBridge.kt), [CompanionFileBridge](../../../data/environment/src/main/java/github/ponyhuang/gimi/data/environment/CompanionFileBridge.kt), [RuntimeFileExchange](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeFileExchange.kt), [RuntimeSkillLibrary](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeSkillLibrary.kt) | Bridge, exchange and Skill tests. Exercise the system picker on device if its contract changes. |

## Ownership and availability

- `:feature:environment` owns the settings UI. `:domain:environment` owns status and execution contracts. `:data:environment` owns the Android client and file and Skill adapters.
- `:environment-runtime` owns the Debian rootfs, terminal, recovery, and managed processes. Gimi ships it as a bundled APK asset and installs it separately. The App calls through a signature-protected provider. The runtime owns its internal service and grants system document access through the platform picker. See the [runtime manifest](../../../environment-runtime/src/main/AndroidManifest.xml).
- Package presence, provider connectivity, rootfs installation, Agent enablement, terminal activity, and API compatibility are separate states. The provider API contract determines compatibility. The APK version code determines whether a bundled update is offered. The update flow rechecks status and requires confirmation before stopping Agent execution, installation, or an active terminal session and returning the installer APK.
- The Agent status tool stays available for diagnosis. The `environment` contribution checks current availability when exposing tools and checks current status again at execution. Live runtime state is excluded from the Agent cache revision.

## How the runtime works

`Agent tool → Android client → Binder → companion provider → PRoot → Debian shell`

The bundled APK supplies the runner. During setup, the companion downloads a Debian root filesystem archive, verifies its digest, and unpacks it into app-private storage. The root filesystem supplies userspace binaries and configuration such as `/bin` and `/etc`. [RootfsInstaller](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RootfsInstaller.kt)

The Android client calls the signature-protected provider over Binder. For a command, the companion starts PRoot, which uses Linux `ptrace` to translate filesystem paths for traced processes. A Debian process opening `/etc/os-release` sees the file under the companion's rootfs. The process uses Android's Linux kernel. PRoot's simulated root identity leaves the companion's Android UID and SELinux permissions in effect. [RuntimeProvider](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeProvider.kt) · [RuntimeEngine](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeEngine.kt) · [PRoot documentation](https://proot-me.github.io/)

The companion owns the shell process and its I/O pipes. It drains stdout and stderr independently and queues stdin so that a command waiting on input does not block Binder calls. The runtime keeps this process state behind the managed job ID. [RuntimeEngine](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeEngine.kt) · [RuntimeJobInput](../../../environment-runtime/src/main/java/github/ponyhuang/gimi/environment/runtime/RuntimeJobInput.kt)

The Android launcher opens LinuxRuntime. The launcher can install the shared Debian filesystem. It starts one Bash session with a PTY through the Termux terminal libraries. The session uses `/home/user` and survives Activity recreation while the companion process lives. The Agent switch controls managed execution and its own installation request. The update action also closes the terminal before opening the package installer.

## Workspaces and processes

A persistent user and conversation identity selects the commands' working directory. The runtime shares its Debian rootfs and home across workspaces. The Android UID boundary separates the companion from Gimi, while workspace keys organize conversation data inside the shared runtime.

The execution wait window only controls when the Agent receives a result. A running result carries a managed job ID. Poll the same job with empty input, submit input only when intended, and stop the job explicitly when needed. Disabling the environment stops managed jobs. Stopping a job leaves files and packages already written in place. Cancellation during the initial wait attempts to stop the started job. If an operation may have partially completed, inspect job or file state before retrying.

## Documents and Skills

App documents cross into a conversation workspace through explicit import. Publishing copies completed output back into the App workspace. The system picker is a separate user-facing entry into runtime documents. The runtime Skill library stores installed Skills and prepares the selected Skill for a conversation before its scripts run. Keep these flows on the domain bridge and owning adapters.

Use the [validation matrix](../testing/testing.md#default-validation) and [Android device procedure](../testing/android-device.md) for the chosen checks.
