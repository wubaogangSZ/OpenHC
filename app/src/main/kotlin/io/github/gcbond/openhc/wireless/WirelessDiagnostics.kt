package io.github.gcbond.openhc.wireless

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import io.github.gcbond.openhc.IdentityLoader
import io.github.gcbond.openhc.connection.BluetoothAddressPolicy
import io.github.gcbond.openhc.connection.DeviceInfo
import io.github.gcbond.openhc.platform.bluetooth.BluetoothStatus
import io.github.gcbond.openhc.platform.wifi.LegacyHotspot
import io.github.gcbond.openhc.settings.AppSettings
import io.github.gcbond.openhc.settings.WirelessPreferences

internal object WirelessDiagnostics {
    fun snapshot(context: Context): String {
        val app = context.applicationContext
        val sdk = Build.VERSION.SDK_INT
        val rows = mutableListOf("无线连接预检（只读） · Android ${Build.VERSION.RELEASE} / API $sdk")
        fun check(label: String, read: () -> String) {
            val result = try { read() } catch (e: RuntimeException) { "无法读取（${e.javaClass.simpleName}）" }
            rows += "$label：$result"
        }
        check("经典蓝牙") {
            val adapter = BluetoothStatus.adapter(app)
            when {
                adapter == null -> "未发现适配器"
                adapter.isEnabled -> "已开启"
                else -> "已关闭，扫码连接前需开启"
            }
        }
        check("蓝牙地址") {
            val address = BluetoothAddressPolicy.chooseForWireless(DeviceInfo.systemBluetoothAddress(app), AppSettings(app).manualBluetoothAddress)
            if (address.address == null) "不可用，需在设置中填写车机真实地址" else "有可用值（未验证真实性）"
        }
        check("热点接口") {
            when {
                app.getSystemService(Context.WIFI_SERVICE) !is WifiManager -> "系统未提供 Wi-Fi 服务"
                !WirelessNetworkPlan.hotspotSupported(sdk) -> "本版本不支持此系统"
                !WirelessNetworkPlan.usesLegacyHotspot(sdk) -> "使用系统本地热点接口，未试开"
                LegacyHotspot.available() -> "找到旧版开热点接口，未试开"
                else -> "找不到旧版开热点接口，当前实现不能开热点"
            }
        }
        if (WirelessNetworkPlan.usesLegacyHotspot(sdk)) check("系统热点状态") {
            val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            when (wifi?.let { LegacyHotspot.state(it) }) {
                10 -> "正在关闭"
                11 -> "已关闭"
                12 -> "正在开启"
                13 -> "已开启（不代表手机已连入）"
                14 -> "系统报告失败"
                else -> "无法读取"
            }
        }
        check("本应用所需权限") {
            val missing = WirelessPermissions.missing(sdk) { WirelessPermissionCheck.granted(app, it) }
            if (missing.isEmpty()) "已授予" else "缺少 ${missing.joinToString { it.substringAfterLast('.') }}"
        }
        check("仅有线模式") { if (WirelessPreferences(app).wiredOnly) "已开启，会阻止无线连接" else "未开启" }
        check("本包连接参数") {
            when (IdentityLoader.load(app)) {
                is IdentityLoader.Result.Loaded -> "已加载"
                IdentityLoader.Result.Missing -> "缺少，不能做完整投屏测试"
                is IdentityLoader.Result.Invalid -> "无效，不能做完整投屏测试"
            }
        }
        rows += "未测试手机蓝牙握手、热点入网或投屏。"
        return rows.joinToString("\n")
    }
}
