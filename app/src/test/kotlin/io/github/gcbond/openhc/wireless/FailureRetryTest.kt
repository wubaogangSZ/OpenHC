package io.github.gcbond.openhc.wireless

import io.github.gcbond.openhc.core.session.WirelessEndReason
import io.github.gcbond.openhc.core.session.WirelessStep
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FailureRetryTest {
    @Test fun discoveryFailureUsesListenerInsteadOfConsumingFiveDials() {
        val failure = WirelessEndReason.ReconnectFailed("连不上手机：连接失败：IOException：Service discovery failed")
        assertEquals(true, FailureRetry.discoveryFailed(failure))
        assertNull(FailureRetry.next(0, failure))
        assertEquals(false, FailureRetry.discoveryFailed(WirelessEndReason.LocalStop))
        assertEquals(false, FailureRetry.discoveryFailed(WirelessEndReason.ReconnectFailed("timeout")))
    }

    @Test fun onlyInboundGroupFailureRearmsListener() {
        val failure = WirelessEndReason.Failed(WirelessStep.WIFI_NETWORK, "timeout")
        assertEquals(true, FailureRetry.retryAsListener(true, failure))
        assertEquals(false, FailureRetry.retryAsListener(false, failure))
        assertEquals(false, FailureRetry.retryAsListener(true, WirelessEndReason.LocalStop))
    }

    @Test fun groupTimeoutGetsFiveExtraAttempts() {
        val timeout = WirelessEndReason.Failed(WirelessStep.WIFI_NETWORK, "timeout")
        assertEquals(listOf(1, 2, 3, 4, 5, null), (0..5).map { FailureRetry.next(it, timeout) })
        assertEquals(5_000L, FailureRetry.DELAY_MS)
    }

    @Test fun pairingAndLocalStopDoNotRedial() {
        assertNull(FailureRetry.next(0, WirelessEndReason.LocalStop))
        assertNull(FailureRetry.next(0, WirelessEndReason.ReconnectFailed("pair", needsPairing = true)))
        assertNull(FailureRetry.next(0, WirelessEndReason.Failed(WirelessStep.AUTH, "auth")))
        assertEquals(1, FailureRetry.next(0, WirelessEndReason.ReconnectFailed("timeout")))
    }
}
