# Android 4.2 Cust 0.3.8 移植记录

日期：2026-12-11。开发分支：`0.3.8-android4-cust`。

## 基准

- 原作者 `android4-support`：`7c10be4a1e9ed596631decd40cc8cbb2075d7f8c`，0.3.8-android4 / 324。
- 车机可用分支 `andriod4_support_cust`：`f553227fa029b79ceec4f17f3c87788902c1bb00`。
- 新分支保留原作者 0.3.8 的认证、音频和投屏实现，按现有接口接入可用版的无线兼容路径。

## 改动位置

| 编号 | 功能 | 主要文件 |
| --- | --- | --- |
| 20261211-01 | 四种无线方式、API 17 直连等待和残组恢复、普通 WiFi 暂离与恢复、实际频率回读与手动信道回退、扫码期间晚到蓝牙补拨、Socket 关闭兼容、ZXing 3.3.3 | `WirelessController.kt`、`WirelessPreferences.kt`、`WirelessNetworkPlan.kt`、`WirelessPlatformExecutor.kt`、`WirelessStartFlow.kt`、`SettingsView.kt`、`WirelessTexts.kt`、`WifiDirectGroup.kt`、`DirectGroupRules.kt`、`LegacyGroupRadio.kt`、`CarHotspot.kt`、`LocalHotspot.kt`、`WirelessOutput.kt`、`WirelessReceiverSession.kt`、`WirelessRunnerBridge.kt`、`SocketRunner.kt`、`libs.versions.toml` |
| 20261211-02 | 首页窗口亮度滑块、手动亮度记忆、自动模式和白天投屏提亮 | `MainActivity.kt`、`HomeView.kt`、`AppSettings.kt`、`DaylightBrightness.kt`、`SettingsView.kt`、`strings_video.xml` |
| 20261211-03 | 首页退出，停止有线与无线连接，拦截退出后的后台启动；主动打开或下次开机恢复 | `MainActivity.kt`、`HomeView.kt`、`OpenHcApp.kt`、`ConnectionController.kt`、`WirelessController.kt`、`BootStartReceiver.kt`、`strings.xml` |
| 20261211-04 | 首页重置蓝牙，先结束扫码监听，再等蓝牙关闭后重新开启；保留配对记录 | `HomeView.kt`、`MainActivity.kt`、`WirelessController.kt`、`BluetoothRecovery.kt`、`strings.xml` |

对应修改处都有不含姓名的 Begin / End 注释，文件顶部维护编号、日期与描述。

## 使用

- 设置 → 连接方式 → 无线方式：车机开热点 / WiFi 直连 / 车机自带热点 / 共享局域网，四项互斥。
- WiFi 直连的手动信道默认关闭。旧可用版使用过信道 7（2442 MHz）；只有实际频率回读失败、等待结束后才允许回退。手动值只是报给手机，不改变实际射频工作信道，也不代表已验证的真实频率。
- 共享局域网需要车机与手机先加入同一网络，再填写网络名称、密码和手机 IPv4。
- 首页亮度范围 10%–100%，重启保留；自动模式使用系统窗口亮度。开启白天投屏提亮时，本地 07:00–18:00 前、非夜间且投屏在前台时提亮。
- 重置蓝牙不清除配对和信任记录。正在连接、投屏、通话或使用有线时，先停止对应会话。

## 安装包

- 包名：`io.github.gcbond.openhc.custtest038`。
- 名称：`OpenHC 0.3.8 Cust`。
- 版本：`0.3.8-android4-cust` / 325，minSdk 16，目标实测环境 API 17。
- 保持已有独立测试版包名和调试签名，可以更新原测试版，并与可用版 `.lan` 并存。
- 新旧包的数据目录独立。首次使用新包需重新配对；手机请求免码回连而新包没有信任记录时，仍会正确拒绝为 `NotTrusted`。
- 本机连接参数、签名文件和 `local.properties` 不纳入提交。

## 验证

- `:app:assembleDebug` 成功。
- 应用、平台和 core session / nearby / auth / common / hisight / dmsdp 共 1,282 项测试通过，无失败或跳过。
- API 17 / 1024×600 模拟器：安装、启动、首页两个按钮与亮度控件、手动亮度重启记忆、切回自动、退出后后台启动拦截和主动打开恢复已验证。
- 设置页四种方式、直连手动信道入口和共享局域网手机 IPv4 输入已检查。
- 新增回归覆盖：共享局域网传递实际手机 IPv4；晚到蓝牙补拨保留扫码监听、不会打断已接入手机；保留可用版残组/信道/频率与蓝牙冷却用例。
- 模拟器没有可用的车机蓝牙/P2P 硬件。本次没有连接实车，仍需验收蓝牙重置和完整无线投屏链路。
