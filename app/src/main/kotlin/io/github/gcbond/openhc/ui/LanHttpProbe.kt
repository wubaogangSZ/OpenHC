package io.github.gcbond.openhc.ui

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

internal object LanHttpProbe {
    fun awaitBrowser(server: ServerSocket, timeoutMs: Int = 90_000): String {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs.toLong())
        fun remaining(): Int {
            val left = deadline - System.nanoTime()
            if (left <= 0) throw SocketTimeoutException("未收到手机浏览器请求")
            return TimeUnit.NANOSECONDS.toMillis(left).coerceAtLeast(1).toInt()
        }
        while (true) {
            server.soTimeout = remaining()
            val client = server.accept()
            try {
                    val input = client.getInputStream().buffered()
                    val bytes = ByteArrayOutputStream()
                    var tail = 0
                    while (bytes.size() < 8192) {
                        client.soTimeout = minOf(remaining(), 1500)
                        val b = input.read()
                        if (b < 0) break
                        bytes.write(b)
                        tail = (tail shl 8) or b
                        if (tail == 0x0d0a0d0a) break
                    }
                    if (tail == 0x0d0a0d0a && bytes.toString("US-ASCII").startsWith("GET / HTTP/")) {
                        client.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 13\r\nConnection: close\r\n\r\nOpenHC LAN OK".toByteArray(Charsets.US_ASCII))
                        return client.inetAddress.hostAddress!!
                    }
            } catch (_: IOException) {
                // Browsers may open and abandon a speculative socket before sending the real GET.
            } finally {
                client.close()
            }
        }
    }
}
