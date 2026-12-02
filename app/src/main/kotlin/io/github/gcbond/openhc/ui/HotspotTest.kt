package io.github.gcbond.openhc.ui

import android.app.AlertDialog
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import io.github.gcbond.openhc.core.nearby.WifiChannels
import io.github.gcbond.openhc.platform.wifi.LegacyHotspot
import io.github.gcbond.openhc.platform.wifi.LocalHotspot
import io.github.gcbond.openhc.platform.wifi.LocalHotspotEvents
import io.github.gcbond.openhc.platform.wifi.LocalHotspotHandle
import io.github.gcbond.openhc.platform.wifi.LocalHotspotOwner
import io.github.gcbond.openhc.settings.DiagnosticLog
import io.github.gcbond.openhc.wireless.WirelessPermissionCheck
import io.github.gcbond.openhc.wireless.WirelessPermissions
import java.net.NetworkInterface
import java.util.BitSet

internal class HotspotTest(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var dialog: AlertDialog? = null
    private var handle: LocalHotspotHandle? = null
    private val timeout = Runnable { finish("测试超时，已请求释放热点") }

    fun close() { dialog?.dismiss() }

    fun show() {
        if (dialog != null) return
        val d = AlertDialog.Builder(context).setTitle("临时热点测试")
            .setMessage("请先关闭其他热点并停止投屏。测试可能断开车机原有 Wi-Fi，结束后若未恢复请手动重连。手机可能使用车机流量。\n\n仅测试 Wi-Fi，不需要蓝牙或 HiCar 配对。")
            .setPositiveButton("开始测试", null).setNegativeButton("关闭", null).create()
        dialog = d
        d.setOnDismissListener {
            main.removeCallbacks(timeout)
            handle?.stop()
            handle = null
            dialog = null
        }
        d.show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
            try { start(d) } catch (e: RuntimeException) { finish("无法开始测试：${e.javaClass.simpleName}") }
        }
    }

    private fun start(d: AlertDialog) {
        val sdk = Build.VERSION.SDK_INT
        val app = context.applicationContext
        val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return finish("系统没有 Wi-Fi 服务")
        val missing = WirelessPermissions.required(sdk).filterNot { it == WirelessPermissions.BLUETOOTH_CONNECT || WirelessPermissionCheck.granted(app, it) }
        if (missing.isNotEmpty()) return finish("请先在系统设置中为本应用授权：${missing.joinToString { it.substringAfterLast('.') }}")
        val owner = LocalHotspotOwner.get(app)
        if (owner.busy) return finish("热点正被使用，请先停止无线连接")
        if (LegacyHotspot.isLegacy(sdk)) {
            when (LegacyHotspot.state(wifi)) {
                10, 12, 13 -> return finish("已有热点或正在切换，请先关闭其他热点，稍后重试")
                11, 14 -> Unit
                else -> return finish("无法确认现有热点状态，未尝试接管热点")
            }
        }
        val events = object : LocalHotspotEvents {
            override fun onReady(hotspot: LocalHotspot) { main.post {
                if (dialog !== d || handle == null) return@post
                DiagnosticLog.log("OpenHC-HotspotTest", "热点已就绪，等待用户在手机上验证入网")
                val basic = "SSID：${hotspot.networkName}\n车机 IPv4：${hotspot.localIp}"
                var report = "$basic\n正在读取可选参数…"
                val toggle = d.getButton(AlertDialog.BUTTON_POSITIVE)
                var visible = false
                toggle.text = "显示密码"
                toggle.isEnabled = true
                fun refresh() {
                    toggle.text = if (visible) "隐藏密码" else "显示密码"
                    d.setMessage(if (visible) "本次密码：${hotspot.passphrase}\n$report" else report)
                }
                refresh()
                toggle.setOnClickListener {
                    visible = !visible
                    refresh()
                }
                kotlin.concurrent.thread(name = "OpenHC-HotspotDetails", isDaemon = true) {
                    val details = try { parameters(hotspot, wifi) } catch (e: RuntimeException) {
                        "$basic\n详细参数不可用：${e.javaClass.simpleName}"
                    } catch (e: LinkageError) { "$basic\n系统不提供部分参数接口" }
                    main.post { if (dialog === d && handle != null) { report = details; refresh() } }
                }
            } }
            override fun onFailed(message: String) = ended("开启失败：$message")
            override fun onLost(message: String) = ended("热点已断开：$message")
            private fun ended(message: String) { main.post { if (dialog === d && handle != null) finish(message) } }
        }
        handle = owner.create(events)
        d.setMessage("正在申请热点并等待车机获得地址…")
        handle?.start()
        main.postDelayed(timeout, 180_000L)
    }

    private fun parameters(h: LocalHotspot, wifi: WifiManager): String {
        val mhz = h.frequencyMhz
        val band = when { WifiChannels.is2g(mhz) -> "2.4 GHz"; WifiChannels.is5g(mhz) -> "5 GHz"; else -> "频段未知" }
        val prefix = try {
            NetworkInterface.getByName(h.interfaceName)?.interfaceAddresses?.firstOrNull { it.address.hostAddress == h.localIp }?.networkPrefixLength
        } catch (_: Exception) { null }
        return buildString {
            appendLine("SSID：${h.networkName}")
            appendLine("无线：$band · $mhz MHz · 信道 ${WifiChannels.channelOf(mhz) ?: "未知"}")
            appendLine("频率来源：${h.frequencySource.label}")
            if (LegacyHotspot.isLegacy(Build.VERSION.SDK_INT)) {
                appendLine("请求模式：WPA2-PSK（不代表手机已协商成功）")
                val c = LegacyHotspot.currentConfiguration(wifi)
                if (c == null) appendLine("系统热点配置：无法读回") else {
                    appendLine("系统密钥管理：${flags(c.allowedKeyManagement, android.net.wifi.WifiConfiguration.KeyMgmt.strings)}")
                    appendLine("协议：${flags(c.allowedProtocols, android.net.wifi.WifiConfiguration.Protocol.strings)} · 隐藏 SSID：${if (c.hiddenSSID) "是" else "否"}")
                    appendLine("单播：${flags(c.allowedPairwiseCiphers, android.net.wifi.WifiConfiguration.PairwiseCipher.strings)} · 组播：${flags(c.allowedGroupCiphers, android.net.wifi.WifiConfiguration.GroupCipher.strings)}")
                }
            } else appendLine("热点安全分类：${h.security.label}（不是协商结果）")
            appendLine("BSSID：${h.bssid}（${h.bssidSource.label}）")
            appendLine("车机 IPv4：${h.localIp}${prefix?.let { "/$it" } ?: ""} · 网卡 ${h.interfaceName}")
            append("DHCP 租约、手机 IP 和实际协商加密：未检测。")
        }
    }

    private fun flags(bits: BitSet?, names: Array<String>): String {
        if (bits == null || bits.isEmpty) return "未报告"
        return (0 until bits.length()).filter { bits[it] }.joinToString("/") { names.getOrNull(it) ?: "#$it" }
    }

    private fun finish(message: String) {
        main.removeCallbacks(timeout)
        handle?.stop()
        handle = null
        dialog?.setMessage(message)
        dialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.apply { isEnabled = false; setOnClickListener(null); text = "已结束" }
        DiagnosticLog.log("OpenHC-HotspotTest", message)
    }
}
