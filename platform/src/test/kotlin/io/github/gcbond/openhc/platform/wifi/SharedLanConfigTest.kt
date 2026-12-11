// 20261211-01        2026-12-11          移植可用分支无线连接
// Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
package io.github.gcbond.openhc.platform.wifi

import kotlin.test.Test
import kotlin.test.assertFailsWith

class SharedLanConfigTest {
    @Test fun onlyAnUnambiguousStationAddressIsUsable() {
        val ip = "192.168.42.12"
        val interfaces = mapOf("wlan0" to setOf(ip), "p2p0" to setOf("192.168.49.1"))
        kotlin.test.assertEquals("wlan0", CarHotspot.stationInterface(ip, interfaces))
        assertFailsWith<IllegalStateException> { CarHotspot.stationInterface(ip, emptyMap()) }
        assertFailsWith<IllegalStateException> { CarHotspot.stationInterface(ip, interfaces + ("eth0" to setOf(ip))) }
    }
    /** 校对合成的共享局域网配置。 */
    private fun check(name: String?, phone: String) = CarHotspot.requireLanConfig(
        name, "192.168.42.12", CarHotspotSettings("test-lan", "test-only", WifiBand.GHZ_2, phone),
    )

    @Test fun matchingNetworkAndPeer() = check("test-lan", "192.168.42.10")

    @Test fun rejectWrongNetworkOrPeer() {
        assertFailsWith<IllegalArgumentException> { check(null, "192.168.42.10") }
        assertFailsWith<IllegalArgumentException> { check("other", "192.168.42.10") }
        assertFailsWith<IllegalArgumentException> { check("test-lan", "192.168.42.12") }
        assertFailsWith<IllegalArgumentException> { check("test-lan", "bad") }
    }
}
// Add 2026-12-11 20261211-01 移植可用分支无线连接 End
