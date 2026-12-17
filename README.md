# OS2 贴贴分享（OS2 TapShare）

> **测试机型**
> - Redmi K50 ➡️ HyperOS 2.0.10.0 Android 14（越狱Root）
> - Xiaomi 13 ➡️ HyperOS 3.0.310.0 Android 16（❌Root）

在 **HyperOS 2 / Android 14** 上使用 HyperOS 3 的“贴贴分享 / TapShare”能力：**接收端和发送端**。

不需要打开本应用；NFC 服务钩子会在后台完成 MiTouch/T4T 握手。另一台开启贴贴分享的 HyperOS 3 手机选中文件后，两台手机背部贴近即可接收文件。发送时，在文件管理选中文件并打开原生分享页，顶部会出现“可碰碰分享”提示，贴合已解锁的 OS3 手机即可发文件。

[![Latest release](https://img.shields.io/github/v/release/bl0035-awa/os2-tapshare)](https://github.com/bl0035-awa/os2-tapshare/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Android%2014%20%2F%20HyperOS%202-3DDC84)](https://github.com/bl0035-awa/os2-tapshare)
[![LSPosed](https://img.shields.io/badge/LSPosed-API%20102-blue)](https://github.com/bl0035-awa/os2-tapshare)
[![Website](https://img.shields.io/badge/website-GitHub%20Pages-6354d9)](https://bl0035-awa.github.io/os2-tapshare/)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

<p align="center">
  <img src="docs/screenshots/main-light.png" width="250" alt="Material 3 light">
  <img src="docs/screenshots/main-dark.png" width="250" alt="Material 3 dark">
  <img src="docs/screenshots/share-hint.png" width="250" alt="原生分享页顶部的可碰碰分享提示">
  <img src="docs/screenshots/icon.png" width="120" alt="App icon">
</p>

## 当前功能

- **双向贴贴分享**
  - **接收（OS3 → OS2）**：OS2 无需停留在任何页面，后台完成 T4T 读取/回写，并通知 Mi Connect 的 `NfcRcvService`；小米互传接收文件。
  - **发送（OS2 → OS3）**：在 OS2 文件管理中长按选中文件；NFC 服务以 reader-as-sender 方式读取 OS3 的闲置 MiTouch 卡片，完成 URL 交换并启动小米互传发送。发送等待期间自动暂停 OS2 的 NFC 监听，结束后恢复。
- **原生分享页顶部提示**：在发送等待已激活、且文件管理打开的原生分享页位于前台时，屏幕顶部显示“可碰碰分享”胶囊；关闭分享页后自动消失。该提示由 Mi Connect 的系统悬浮窗实现，不替换原生分享 UI。
- **MiTouch / T4T 握手**：读取 OS3 端的 oneHop URI，并向远端写入本机 oneHop URL；读取/写入失败会中止握手。
- **本机 URL 捕获**：钩住 Mi Connect 的 `NfcHelper.saveLocalUrl`，实时把本机 oneHop URL 保存到系统设置；不包含固定测试设备回退。
- **自动分发**：在 `com.android.nfc` 的 `NfcDispatcher#dispatchTag` 中拦截 MiTouch 标签，后台完成 T4T 后通知 Mi Connect。
- **分享页发送保持**：文件管理打开原生分享页时会停止 Activity 并注销 TapShare 发送回调；模块在文件管理进程保留发送回调，并缓存分享 Intent 中的文件 URI，供 TapShare 回调使用。
- **避免打断**：开启贴贴分享或处于发送等待时，屏蔽 TSM 的 RF_ON 快捷交通卡自动弹出；交通卡数据与 SE 路由未改动。
- **TapTop 兼容**：OS3 偶尔只发送 `tap_top` 外部记录时，不进入 OS2 的标签选择器，并在后台尝试 T4T。
- **Material 3 界面**：跟随系统 / 浅色 / 深色，以及动态取色（Material You）/ 经典 M3 两种配色方案。
- **自适应启动图标**：紫色渐变、浅色圆形与分享徽标，附带 Android 13 单色主题图标层。

## 状态与限制

- ✅ **接收端**已完成，并在 K50 上实测接收约 28 MB 文件成功。
- ✅ **发送端**已在 K50 → Xiaomi 13 上实测成功；2.15 使用原生分享页发送图片（285,019 字节）时，MiShare 任务返回 `terminal=SUCCESS`。
- ✅ **分享页顶部“可碰碰分享”提示**已实测：选中文件 → 发送 → 提示出现 → 贴合发送成功 → 关闭分享页后提示消失。
- ⚠️ **OS3 原版系统分享面板未移植**：OS3 的分享面板是 Android 16（minSdk 36）的系统组件，不能直接安装在 Android 14 上；当前保留 OS2 原生分享页，并在顶部叠加“可碰碰分享”提示。
- ⚠️ **必须启用“文件管理”作用域**（`com.android.fileexplorer`）才能使用分享页发送与顶部提示。未启用时，仍可采用“选中文件后直接贴合”的发送路径。
- ⚠️ 分享页发送依赖文件管理 `8.2.3.2` 的 TapShare 生命周期与 Intent 结构；升级文件管理后可能需要适配。
- ⚠️ 发送等待约 60 秒；等待期间 K50 不会作为 NFC 标签被其他手机读取，等待结束后自动恢复。
- ⚠️ 顶部提示仅在 TapShare 等待被激活且原生分享页在前台时显示；其他应用的普通分享页不会自动获得发送回调。
- ⚠️ 当前验证场景是文件管理；其他小米应用的 TapShare 发送未逐一测试。
- 部分 OS3 发送端状态下只会发出 `tap_top` 外部记录而不是 oneHop URL；此时模块不会弹出标签选择器，但传输可能不会开始，重新长按选中文件后再试。
- **🧪实验性模块**：涉及系统 NFC 服务、文件管理和小米互传，使用前请自行评估风险并备份数据。

## 测试环境

- Redmi K50（rubens），HyperOS 2.0.10.0，Android 14（API 34），越狱Root
- 对照机：Xiaomi 13（fuxi），HyperOS 3.0.310.0，Android 16，未 Root
- LSPosed 2.2.2（API 102），Zygisk Next 1.5.3
- 组件版本：
  - 小米互传 `com.miui.mishare.connectivity` 4.13.13
  - Mi Connect `com.xiaomi.mi_connect_service` 5.1.302.10
  - 设备互联 `com.milink.service` 17.2.9.0
  - 文件管理 `com.android.fileexplorer` 8.2.3.2

这些小米组件不包含在本仓库中。

## 安装

1. 从 [Releases](https://github.com/bl0035-awa/os2-tapshare/releases/latest) 下载最新 APK 并安装。

   > **2.16 包名变更**：`com.k50.tapshare` → `io.github.os2tapshare.tapshare`。如果已安装旧版，请先卸载旧包（`com.k50.tapshare`），安装新版后在 LSPosed 中启用新模块并重新勾选下面的 5 个作用域，然后重启。
2. 在 LSPosed 中启用本模块，并勾选以下作用域：
   - 小米互传（`com.miui.mishare.connectivity`）
   - 小米互联通信服务（`com.xiaomi.mi_connect_service`）
   - 设备互联（`com.milink.service`）
   - **文件管理（`com.android.fileexplorer`）**
   - NFC 服务（`com.android.nfc`）
3. K50 需将小米互传、Mi Connect、设备互联更新到与 OS3 对齐的版本（见上方测试环境），并在
   **设置 → 更多连接 → 小米互传** 中打开“贴贴分享”。
4. 首次使用前请在小米互传中开关一次“贴贴分享”，让 Mi Connect 钩子生成本机 oneHop URL；模块只使用这个实时 URL，不使用固定测试设备回退。
5. **首次启用模块、新增文件管理作用域或更新钩子后**，重启手机最稳妥。仅更新界面时不影响已加载的钩子。
6. 保持两台手机亮屏解锁，NFC、蓝牙和 WLAN 开启。

### 接收（OS3 → OS2）

在 OS3 手机的文件管理中长按选中一个文件并停留在选中页，将两台手机背部贴合。K50 不需要打开本应用。

### 发送（OS2 → OS3）

1. 在 OS2 的文件管理中长按选中文件（底部出现选中工具栏）。
2. 点“发送”，进入原生分享页；顶部出现“可碰碰分享”提示。
3. 保持 OS3 解锁并处于空闲页面（不要打开它自己的分享页），将两台手机背部贴合。
4. 发送完成后取消选择即可；等待超时或取消后 NFC 监听会自动恢复。

也可以不打开分享页：选中文件后直接贴合发送（此路径在 2.10 已实测，2.15 仍保留）。

模块内还有一个“接收监听页（调试）”，用于在前台 reader-mode 下手动测试接收；正常全局接收不需要打开它。

## 工作原理

- `HookEntry` 绕过小米互传 4.13.x 的 TapShare 版本门槛，让设置入口和 OneHop 服务可用。
- 在 Mi Connect 中钩住 `NfcHelper` 支持判断以及 `saveLocalUrl` / `startWaitTransmit`，生成并记录本机 oneHop URL 与 60 秒发送等待。
- 在 `com.android.nfc` 中钩住 `NfcDispatcher#dispatchTag`：接收时识别 oneHop URL 或 MiTouch `tap_top` 外部记录并完成 T4T 回写；发送时使用 reader-as-sender 的闲置卡片流程读取 OS3 URL、写入本机 URL 并通知 Mi Connect。
- 在文件管理进程中钩住 `TapShareManager` 的注销回调与注册回调；打开分享页时保留 TapShare 发送状态。文件管理构建分享 Intent（`IntentBuilder.buildSendFile` / `Intent.createChooser`）时缓存 URI，并在 `getTapShareData()` 因选区已清空返回空时提供后备数据。
- 在 Mi Connect 中启动轻量顶层 Activity 监控，在原生分享页位于前台且发送等待有效时，通过已授权的系统悬浮窗显示“可碰碰分享”。
- 在 `com.android.nfc` 中阻断发给 TSM 的 `com.miui.nfc.action.RF_ON` 快捷卡启动，避免交通卡界面抢占。
- 应用层使用 Material 3 颜色角色；Android 12+ 支持读取系统 Material You 动态调色板，否则回退到经典 M3 基准色。

## 构建

需要 Windows PowerShell、JDK、Python 3、Android SDK Platform 35 和 Build-Tools 35.0.1。

1. 将 Xposed API 82 jar 放到 `libs/xposed-api-82.jar`（仓库不附带，见 [`libs/README.md`](libs/README.md)）。
2. 如 `python` 不在 PATH 中，设置 `$env:PYTHON` 指向 Python 可执行文件。
3. 在仓库根目录运行：

   ```powershell
   powershell -ExecutionPolicy Bypass -File .\build.ps1
   ```

输出为 `TapShareOS2-2.16.apk`。构建脚本会在缺少 `debug.keystore` 时生成一个新密钥；其签名与 Release APK 不同，覆盖安装前需注意签名一致性。

## 仓库结构

```text
src/main/java/io/github/os2tapshare/tapshare/   模块、NFC/T4T、分享页 Hook 与界面源码
src/main/res/                     Material 3 资源、图标、主题
src/main/AndroidManifest.xml      模块声明与作用域
build.ps1 / add_entries.py        无 Gradle 构建脚本
docs/screenshots/                 界面与分享页提示截图
libs/                             Xposed API 放置位置（jar 不提交）
THIRD_PARTY_NOTICES.md            第三方声明
```

## 致谢与声明

- 感谢 LSPosed / Xposed 提供的模块框架；
- 界面图标基于 Google Material Design Icons（Apache-2.0，详见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) 和 [`LICENSES/Apache-2.0.txt`](LICENSES/Apache-2.0.txt)）；
- 本项目为非官方研究/互操作性项目，与小米科技有限责任公司无关，不包含小米专有 APK 或 framework JAR。

## 贡献

欢迎提交 Issue 与 Pull Request；参与前请阅读 [`CONTRIBUTING.md`](CONTRIBUTING.md)。

## License

本项目源码采用 **GNU General Public License v3.0（GPLv3 / GPL-3.0-only）** 开源，详见 [`LICENSE`](LICENSE)。Copyright (C) 2026 bl0035-awa。

> 历史说明：`v2.2` 标签及其之前的提交曾以 MIT License 发布；从当前 `main` 起，项目源码改为 GPLv3。此前已按 MIT 获取的副本仍可按 MIT 使用。

Material Design Icons 与构建依赖各自保留原许可，详见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) 和 [`LICENSES/Apache-2.0.txt`](LICENSES/Apache-2.0.txt)。
