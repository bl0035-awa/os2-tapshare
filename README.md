# OS2 贴贴分享（OS2 TapShare）

在 **HyperOS 2 / Android 14** 上启用 HyperOS 3 的“贴贴分享 / TapShare”接收端。

K50 不需要打开本应用；NFC 服务钩子会在后台完成 MiTouch/T4T 握手。另一台开启贴贴分享的 HyperOS 3 手机选中文件后，两台手机背部贴近即可接收文件。

[![Latest release](https://img.shields.io/github/v/release/bl0035-awa/os2-tapshare)](https://github.com/bl0035-awa/os2-tapshare/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Android%2014%20%2F%20HyperOS%202-3DDC84)](https://github.com/bl0035-awa/os2-tapshare)
[![LSPosed](https://img.shields.io/badge/LSPosed-API%20102-blue)](https://github.com/bl0035-awa/os2-tapshare)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

<p align="center">
  <img src="docs/screenshots/main-light.png" width="250" alt="Material 3 light">
  <img src="docs/screenshots/main-dark.png" width="250" alt="Material 3 dark">
  <img src="docs/screenshots/icon.png" width="120" alt="App icon">
</p>

## 当前功能

- **全局自动接收**：接收时无需打开本应用，K50 也无需停留在任何页面；
- **MiTouch / T4T 握手**：读取 OS3 端的 oneHop URI，并向远端写入本机 oneHop URL；
- **本机 URL 捕获**：钩住 Mi Connect 的 `NfcHelper.saveLocalUrl`，实时把本机 oneHop URL 保存到系统设置；不包含固定测试设备回退；
- **自动分发**：在 `com.android.nfc` 的 `NfcDispatcher#dispatchTag` 中拦截 MiTouch 标签，后台完成 T4T 后通知 Mi Connect；
- **避免打断**：开启“贴贴分享”时屏蔽 TSM 的 RF_ON 快捷交通卡自动弹出；
- **TapTop 兼容**：OS3 偶尔只发送 `tap_top` 外部记录时，不进入 OS2 的标签选择器，并在后台尝试 T4T；
- **Material 3 界面**：跟随系统 / 浅色 / 深色，以及动态取色（Material You）/ 经典 M3 两种配色方案；
- **自适应启动图标**：紫色渐变、浅色圆形与分享徽标，附带 Android 13 单色主题图标层。

已验证从 HyperOS 3 手机向 K50 实际传输约 28 MB 文件成功。

## 状态与限制

- ✅ 接收端：已完成并在 Redmi K50 上实测。
- ❌ **发送端未移植**：OS2 自带相册、文件管理和分享面板缺少 TapShare 发送端 SDK，K50 目前不能主动发起贴贴分享。
- 部分 OS3 发送端状态下只会发出 `tap_top` 外部记录而不是 oneHop URL；此时模块不会弹出标签选择器，但传输可能不会开始，重新长按选中文件后再试。
- 贴贴分享开启时，交通卡快捷卡的自动弹出会被屏蔽；交通卡数据与 SE 路由未改动。需要恢复自动弹出时，关闭贴贴分享开关即可。
- **实验性模块**：涉及系统 NFC 服务，使用前请自行评估风险并备份数据。

## 测试环境

- Redmi K50（rubens），HyperOS 2.0.10.0.ULNCNXM，Android 14（API 34）
- 对照发送端：Xiaomi 13（fuxi），Android 16 / HyperOS OS3.0
- LSPosed 2.2.2（API 102），Zygisk Next 1.5.3
- 组件版本：
  - 小米互传 `com.miui.mishare.connectivity` 4.13.13
  - Mi Connect `com.xiaomi.mi_connect_service` 5.1.302.10
  - 设备互联 `com.milink.service` 17.2.9.0

这些小米组件不包含在本仓库中。

## 安装

1. 从 [Releases](https://github.com/bl0035-awa/os2-tapshare/releases/latest) 下载最新 APK 并安装。
2. 在 LSPosed 中启用本模块，并勾选以下作用域：
   - 小米互传（`com.miui.mishare.connectivity`）
   - 小米互联通信服务（`com.xiaomi.mi_connect_service`）
   - 设备互联（`com.milink.service`）
   - NFC 服务（`com.android.nfc`）
3. K50 需将小米互传、Mi Connect、设备互联更新到与 OS3 对齐的版本（见上方测试环境），并在
   **设置 → 更多连接 → 小米互传** 中打开“贴贴分享”。
4. 首次使用前请在小米互传中开关一次“贴贴分享”，让 Mi Connect 钩子生成本机 oneHop URL；模块只使用这个实时 URL，不使用固定测试设备回退。
5. **首次启用模块或更新钩子后**，重启手机最稳妥，或强行停止上述作用域应用和 NFC 服务以重新加载模块。仅更新界面时不影响已加载的钩子。
6. 保持 K50 亮屏解锁，NFC、蓝牙和 WLAN 开启。
7. 在 OS3 手机的文件管理中长按选中一个文件并停留在选中页，将两台手机背部贴合。K50 不需要打开本应用。

模块内还有一个“接收监听页（调试）”，用于在前台 reader-mode 下手动测试接收；正常全局接收不需要打开它。

## 工作原理

- `HookEntry` 绕过小米互传 4.13.x 的 TapShare 版本门槛，让设置入口和 OneHop 服务可用；
- 在 Mi Connect 中钩住 `NfcHelper` 支持判断以及 `saveLocalUrl` / `startWaitTransmit`，生成并记录本机 oneHop URL；
- 在 `com.android.nfc` 中钩住 `NfcDispatcher#dispatchTag`：识别 oneHop URL 或 MiTouch `tap_top` 外部记录后，跳过 OS2 的网页链接/标签选择器；后台线程通过 IsoDep 完成 T4T 读取与回写（`E105`），然后向 Mi Connect 的 `NfcRcvService` 转发对端 URL；
- 在 `com.android.nfc` 中阻断发给 TSM 的 `com.miui.nfc.action.RF_ON` 快捷卡启动，避免交通卡界面抢占；
- 应用层使用 Material 3 颜色角色，Android 12+ 支持读取系统 Material You 动态调色板，否则回退到经典 M3 基准色。

## 构建

需要 Windows PowerShell、JDK、Python 3、Android SDK Platform 35 和 Build-Tools 35.0.1。

1. 将 Xposed API 82 jar 放到 `libs/xposed-api-82.jar`（仓库不附带，见 [`libs/README.md`](libs/README.md)）。
2. 如 `python` 不在 PATH 中，设置 `$env:PYTHON` 指向 Python 可执行文件。
3. 在仓库根目录运行：

   ```powershell
   powershell -ExecutionPolicy Bypass -File .\build.ps1
   ```

输出为 `TapShareOS2-2.2.apk`。构建脚本会在缺少 `debug.keystore` 时生成一个新密钥；其签名与 Release APK 不同，覆盖安装前需注意签名一致性。

## 仓库结构

```text
src/main/java/com/k50/tapshare/   模块与界面源码
src/main/res/                     Material 3 资源、图标、主题
src/main/AndroidManifest.xml      模块声明与作用域
build.ps1 / add_entries.py        无 Gradle 构建脚本
docs/screenshots/                 界面截图
libs/                             Xposed API 放置位置（jar 不提交）
THIRD_PARTY_NOTICES.md            第三方声明
```

## 致谢与声明

- 感谢 LSPosed / Xposed 提供的模块框架；
- 界面图标基于 Google Material Design Icons（Apache-2.0，详见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) 和 [`LICENSES/Apache-2.0.txt`](LICENSES/Apache-2.0.txt)）；
- 本项目为非官方研究/互操作性项目，与小米无关，不包含小米专有 APK 或 framework JAR。

## 贡献

欢迎提交 Issue 与 Pull Request；参与前请阅读 [`CONTRIBUTING.md`](CONTRIBUTING.md)。

## License

本项目源码采用 **GNU General Public License v3.0（GPLv3 / GPL-3.0-only）** 开源，详见 [`LICENSE`](LICENSE)。Copyright (C) 2026 bl0035-awa。

> 历史说明：`v2.2` 标签及其之前的提交曾以 MIT License 发布；从当前 `main` 起，项目源码改为 GPLv3。此前已按 MIT 获取的副本仍可按 MIT 使用。

Material Design Icons 与构建依赖各自保留原许可，详见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) 和 [`LICENSES/Apache-2.0.txt`](LICENSES/Apache-2.0.txt)。
