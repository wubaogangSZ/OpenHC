// 20261211-01        2026-12-11          移植可用分支无线连接
// Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
package io.github.gcbond.openhc.platform.wifi

import android.os.SystemClock
import java.io.File

/** Optional read-only vendor utilities. Never use the station interface or log raw status output. */
internal object LegacyGroupRadio {
    /** 仅回读指定 P2P 网卡的实际频率，不修改驱动状态。 */
    fun read(iface: String, ssid: String): Pair<Int, String>? {
        if (!Regex("[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,14}").matches(iface)) return null
        for (tool in listOf("iw", "wpa_cli", "iwconfig")) {
            val path = listOf("/system/bin", "/system/xbin", "/vendor/bin").map { File(it, tool) }.firstOrNull { it.canExecute() } ?: continue
            val args = when (tool) {
                "iw" -> listOf("dev", iface, "info")
                "wpa_cli" -> listOf("-i", iface, "status")
                else -> listOf(iface)
            }
            val output = runCatching { query(listOf(path.path) + args) }.getOrNull() ?: continue
            parse(tool, output, iface, ssid)?.let { return it to tool }
        }
        return null
    }

    /** 从命令结果中提取有效频率和来源。 */
    internal fun parse(tool: String, text: String, iface: String, ssid: String): Int? {
        val lines = text.lineSequence().map { it.trim() }.toList()
        val mhz = when (tool) {
            "iw" -> if ("Interface $iface" in lines) Regex("channel \\d+ \\((\\d+) MHz\\)").find(text)?.groupValues?.get(1)?.toIntOrNull() else null
            "wpa_cli" -> if (ssid.isNotEmpty() && "ssid=$ssid" in lines && lines.any { it == "mode=P2P GO" || it == "mode=AP" }) lines.firstOrNull { it.startsWith("freq=") }?.substringAfter('=')?.toIntOrNull() else null
            "iwconfig" -> if (text.trimStart().takeWhile { !it.isWhitespace() } == iface) Regex("Frequency[:=](\\d+\\.\\d+) GHz").find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.let { Math.round(it * 1000).toInt() } else null
            else -> null
        }
        return mhz?.takeIf(LocalHotspotRules::isWifiChannelFrequency)
    }

    /** 限时读取厂商网卡状态，不执行配置操作。 */
    private fun query(args: List<String>): String? {
        val process = ProcessBuilder(args).redirectErrorStream(true).start()
        return try {
            val end = SystemClock.elapsedRealtime() + 750
            while (SystemClock.elapsedRealtime() < end) {
                val status = try { process.exitValue() } catch (_: IllegalThreadStateException) { Thread.sleep(25); continue }
                return if (status == 0) process.inputStream.bufferedReader().use { it.readText() } else null
            }
            null
        } finally { process.destroy() }
    }
}
// Add 2026-12-11 20261211-01 移植可用分支无线连接 End
