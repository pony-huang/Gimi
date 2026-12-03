# Android 工具与设备验证

[English](../../en/testing/android-device.md) · 简体中文

适用于在 Android 上部署、检查或验证应用的开发者和代理。按[测试与验证](testing.md)选择检查范围。

## 工具选择

- 项目、部署、启动、截图、布局和模拟器操作优先使用 `android` CLI。先查看 `android help <command>`。
- 用普通 `android run` 部署和启动，用 `android layout` 检查 UI 层级，用 `android layout --diff` 查看局部变化，用 `android screen capture` 补充截图。目视检查采集的 PNG。
- 仅在任务明确要求连接调试器时使用 `android run --debug`。部分真机会停在 “Waiting For Debugger”，导致 Activity 和 Compose 层级无法出现。
- 用 `adb devices -l` 发现设备。CLI 没有设备列表命令，并且可能无法解析无线 mDNS 序列号（如 `adb-tls`）。每次操作前重新获取序列号。
- 除设备发现外，仅当 CLI 不可用、执行失败或缺少所需操作时，对该步骤使用 ADB。记录原因，随后恢复使用 CLI。

## 设备验证

- 安装、UI、权限、系统边距和硬件行为优先使用当前连接的真机。仅在没有合适真机或任务要求时使用模拟器，并记录原因。不要硬编码厂商、型号或序列号。
- 构建并在所选设备上运行。

```powershell
.\gradlew.bat app:assembleDebug
android run --device "$serial" --apks=app\build\outputs\apk\debug\app-arm64-v8a-debug.apk
```

- `android run` 或 `android screen capture` 无法解析序列号时，按需改用 `adb -s "$serial" install -r <apk>`、`adb -s "$serial" shell monkey -p <applicationId> -c android.intent.category.LAUNCHER 1` 或 `adb -s "$serial" exec-out screencap -p > temp/screen.png`。记录回退原因。
- 用 `android layout --device "$serial" --pretty` 查看层级、文本和坐标，用 `android screen capture -o temp/device-screen.png` 截图。CLI 无法解析设备时，用 `adb -s "$serial" shell uiautomator dump` 和 `cat` 读取层级。仅在 CLI 缺少所需输入操作时使用范围明确的 `adb -s "$serial" shell input ...`。
- 设备休眠或应用未在前台且 CLI 无法唤醒时，只使用 `adb -s "$serial" shell input keyevent KEYCODE_WAKEUP`，再检查布局或截图。不得绕过设备安全保护。报告模型选择等验证留下的持久改动。
