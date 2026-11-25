package io.github.gcbond.openhc.ui

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LanHttpProbeTest {
    @Test fun ignoresAbandonedConnectionsBeforeBrowserGet() {
        val loop = InetAddress.getByName("127.0.0.1")
        ServerSocket(0, 4, loop).use { server ->
            val result = FutureTask { LanHttpProbe.awaitBrowser(server, 7000) }
            Thread(result).start()
            Socket(loop, server.localPort).close()
            Socket(loop, server.localPort).use { client ->
                client.soTimeout = 5000
                client.getOutputStream().write("GET / HTTP/1.1\r\nHost: localhost\r\n\r\n".toByteArray())
                assertEquals("OpenHC LAN OK", client.getInputStream().bufferedReader().readText().substringAfter("\r\n\r\n"))
            }
            assertEquals("127.0.0.1", result.get(5, TimeUnit.SECONDS))
        }
    }

    @Test fun idleProbeExpires() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use {
            assertFailsWith<SocketTimeoutException> { LanHttpProbe.awaitBrowser(it, 100) }
        }
    }
}
