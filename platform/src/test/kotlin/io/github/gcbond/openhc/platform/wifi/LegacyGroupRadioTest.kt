// 20261211-01        2026-12-11          移植可用分支无线连接
// Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
package io.github.gcbond.openhc.platform.wifi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LegacyGroupRadioTest {
    /** 验证旧系统网卡输出中的频率解析。 */
    private fun parse(tool: String, output: String) = LegacyGroupRadio.parse(tool, output, "p2p0", "DIRECT-demo")

    @Test fun readsActualInterfaceChannel() {
        assertEquals(2442, parse("iw", "Interface p2p0\n  channel 7 (2442 MHz), width: 20 MHz"))
        assertEquals(2412, parse("iwconfig", "p2p0  IEEE 802.11  Frequency:2.412 GHz"))
        assertEquals(5180, parse("wpa_cli", "mode=P2P GO\nssid=DIRECT-demo\nfreq=5180"))
    }

    @Test fun ignoresStationAndUnverifiedValues() {
        assertNull(parse("iw", "Interface wlan0\n channel 7 (2442 MHz)"))
        assertNull(parse("iwconfig", "wlan0  Frequency:2.412 GHz"))
        assertNull(parse("wpa_cli", "mode=station\nssid=DIRECT-demo\nfreq=2412"))
        assertNull(parse("wpa_cli", "mode=P2P GO\nssid=DIRECT-old\nfreq=2412"))
        assertNull(parse("iw", "Interface p2p0\n channel 7 (1234 MHz)"))
    }
}
// Add 2026-12-11 20261211-01 移植可用分支无线连接 End
