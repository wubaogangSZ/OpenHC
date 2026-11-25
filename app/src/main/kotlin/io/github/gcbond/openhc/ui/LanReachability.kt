package io.github.gcbond.openhc.ui

import android.app.AlertDialog
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean

/** One request, on the Wi-Fi IPv4 only. No credentials or device data in the response. */
internal object LanReachability {
    @Suppress("DEPRECATION")
    fun show(context: Context) {
        val dialog = AlertDialog.Builder(context).setTitle("局域网互通测试").setMessage("正在准备…")
            .setNegativeButton("关闭", null).create()
        val main = Handler(Looper.getMainLooper())
        val closed = AtomicBoolean(false)
        val socket = ServerSocket()
        fun update(text: String) { main.post { if (!closed.get()) dialog.setMessage(text) } }
        dialog.setOnDismissListener { closed.set(true); runCatching { socket.close() } }
        dialog.show()
        kotlin.concurrent.thread(isDaemon = true, name = "OpenHC-LanCheck") {
            try {
                socket.use { server ->
                    val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    val raw = wifi?.connectionInfo?.ipAddress ?: 0
                    require(raw != 0) { "车机 Wi-Fi 没有 IPv4 地址" }
                    val ip = InetAddress.getByAddress(ByteArray(4) { (raw ushr (8 * it)).toByte() })
                    server.bind(InetSocketAddress(ip, 0), 1)
                    server.soTimeout = 90_000
                    update("手机浏览器打开：http://${ip.hostAddress}:${server.localPort}/\n90 秒内有效；成功后显示手机 IP。")
                    server.accept().use { client ->
                        client.soTimeout = 3000
                        val input = client.getInputStream().buffered()
                        val bytes = java.io.ByteArrayOutputStream()
                        var tail = 0
                        while (bytes.size() < 8192) {
                            val b = input.read()
                            if (b < 0) break
                            bytes.write(b)
                            tail = (tail shl 8) or b
                            if (tail == 0x0d0a0d0a) break
                        }
                        require(tail == 0x0d0a0d0a && bytes.toString("US-ASCII").startsWith("GET / ")) { "未收到完整的浏览器请求，请重试" }
                        client.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 13\r\nConnection: close\r\n\r\nOpenHC LAN OK".toByteArray(Charsets.US_ASCII))
                        update("车机收到连接：${client.inetAddress.hostAddress}\n若来自你的手机，请把此地址填入手机 IPv4。此测试不代表 HiCar 已连接。")
                    }
                }
            } catch (e: Exception) { update("测试未完成：${e.message ?: e.javaClass.simpleName}") }
        }
    }
}
