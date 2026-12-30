# AssistGuard · 小布解锁助手

> **免 Root、无需 Shizuku 常驻**，专治国行 ColorOS 16 / 17（OPPO / 一加 / 真我）默认数字助理被小布助手锁定、长按电源键硬编码、一键问屏无法使用原生谷歌圈选即搜（Circle to Search）的问题。

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-9%2B%20%7C%20ColorOS%2017%20Tested-3DDC84.svg)](#)

---

## 核心特性

1. **毫秒级防篡改锁定默认数字助理（`ContentObserver`）**
   - 实时监听 `Settings.Secure` 中的 `assistant`、`voice_interaction_service`、`assist_structure_enabled` 与 `assist_screenshot_enabled`。
   - 系统 OTA 更新或小布试图劫持默认数字助理时毫秒级自动夺回 `GsaVoiceInteractionService`，不丢屏幕上下文与截图授权。
2. **对抗 ColorOS 17 重启自动关闭侧载无障碍**
   - 针对 ColorOS 17 `OplusRiskAccessibilityController` 在重启解锁后 1 秒关停侧载无障碍服务的机制，内置 `isAccessibilityTool="true"`、`ContentObserver` 实时监听，以及 `BootHealReceiver` 开机解锁 `+0.5s / +1.8s / +4.0s` 三段阶梯自愈（自动保留其它已启用的无障碍服务，带熔断保护）。
3. **~350ms 原生 VIS 直达 Gemini 底部悬浮栏（`FloatyActivity`）+ 僵死自愈**
   - 深度修复 ColorOS 17 容易将 `GsaVoiceInteractionService` 卡死在 `mBound=true, mService=null` 僵死状态导致 `ENTRYPOINT_SESSION` 失效的问题：触发异常时自动执行免 Root `240ms` 重绑脉冲唤醒服务（支持首页「一键锁定/唤醒 Google」手动唤醒）。
   - 直接通过原生 `IVoiceInteractionManagerService.showSessionFromSession` 在当前界面下方 **~350ms 秒弹 `[ + 问问 Gemini 🎤 Live ]` 底部悬浮栏**（自带自动收音与当前屏幕圈选提问），不跳全屏 App；点击右侧 Live 图标切后台即可缩为原生常驻悬浮球（`LrLive FAB`）。
4. **22ms 原生谷歌圈选即搜（Circle to Search）与 Gemini Live 快捷直达**
   - 无需 Shizuku 常驻、无需 Root，22ms 直接拉起原生全屏彩光圈选浮层。
   - 额外内置 **Gemini Live 实时语音**、**Live 全屏屏幕识别**、**Live 摄像头视觉识别** 一键自动直达入口（在系统录屏授权框前自动停下交由用户确认），同时支持 **Claude / Grok 悬浮助理**、ChatGPT、DeepSeek 等目标切换。
5. **长按电源键 / 语音唤醒 / 小布问屏拦截转接**
   - **不要冻结小布助手**：保持小布可唤起状态，检测到小布语音浮窗时自动返回关闭 + `35ms` `AudioFocusRequest` 抢占释放麦克风 + 转接至所选 AI。
   - 原生适配 ColorOS 17 一键问屏 / 识屏包名（`com.oplus.viewtalk`、`com.coloros.colordirectservice`、`com.coloros.ocrscanner`、`com.coloros.baseocrscanner`），严格排除 `com.oplus.screenshot` 与 `com.oplus.screenrecorder`，绝不影响三指截屏与录屏。
   - 内置 **15 秒新弹窗包名捕捉器**，未来系统更新改包名也可免发版直接适配。
6. **零闪烁物理音量键 + 快捷磁贴 + 通知栏入口**
   - **音量+ 与 音量- 同按**：零闪烁直达目标 AI。
   - **长按音量+（0.42s）**：零闪烁 22ms 唤起原生谷歌圈选即搜（短按仍正常调高音量）。
   - 提供控制中心快捷磁贴、应用长按快捷方式及守护通知栏快捷按钮。
7. **极致轻量**：无冗余三方框架依赖，正式签名安装包仅约 **133 KB**。

---

## 快速上手（免 Root 一次性授权）

> **注意**：不建议在免 Root 环境下冻结或卸载小布助手（`com.heytap.speechassist`），否则 ColorOS 17 硬编码的长按电源键将彻底无响应。

### 1. 安装 APK
在 [Releases](../../releases) 下载最新的 `AssistGuard-v1.2.0.apk` 并安装到手机。

### 2. ColorOS 17 免 Root 一次性 ADB 授权（重启与 OTA 更新永久保留）

> **ColorOS 17 关键提示**：ColorOS 17 将旧版开发者选项中的「禁止权限监控」改名为 **「禁用系统优化」**（位于 `开发者选项 → 应用` 分类中、`停止限制子进程` 下方），且在简体中文下默认隐藏。

电脑连接手机开启 USB 调试后，按以下 2 步执行：

**第一步：显示 ColorOS 17 隐藏的「禁用系统优化」开关**
```bash
adb shell settings put secure system_opt_enable 1
```
然后重新打开手机 **设置 → 开发者选项 → 应用**，找到并打开 **「禁用系统优化」**（等待 5 秒确认）。

**第二步：授予免 Root 永久权限与后台白名单**
```bash
adb shell pm grant io.github.assistguard android.permission.WRITE_SECURE_SETTINGS
adb shell pm grant io.github.assistguard android.permission.POST_NOTIFICATIONS
adb shell appops set io.github.assistguard ACCESS_RESTRICTED_SETTINGS allow
adb shell appops set io.github.assistguard RUN_IN_BACKGROUND allow
adb shell appops set io.github.assistguard RUN_ANY_IN_BACKGROUND allow
adb shell dumpsys deviceidle whitelist +io.github.assistguard
```

> 授权完成后，**可立即回到开发者选项把「禁用系统优化」关回**，不影响已授予的 `WRITE_SECURE_SETTINGS` 权限，也不会增加后台耗电。打开 **小布解锁助手** 首页看到 4 项全绿即表示全部就绪。

---

## 本地编译指南

- **环境要求**：JDK 17+、Android SDK（`compileSdk 36` / `build-tools 36.0.0`）、Gradle 8.11+
- **Debug 构建**：
  ```bash
  gradle assembleDebug
  ```
- **Release 签名构建**：
  在项目根目录创建 `keystore.properties`（已被 `.gitignore` 忽略）：
  ```properties
  storeFile=../keystore/your_key.jks
  storePassword=your_store_password
  keyAlias=your_alias
  keyPassword=your_key_password
  ```
  然后执行：
  ```bash
  gradle assembleRelease
  ```

---

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。仅依赖 [LSPosed/AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass)。
