package io.github.gcbond.openhc.wireless

import io.github.gcbond.openhc.core.session.WirelessEndReason
import io.github.gcbond.openhc.core.session.WirelessStep

internal object FailureRetry {
    const val LIMIT = 5
    const val DELAY_MS = 5_000L

    fun discoveryFailed(reason: WirelessEndReason?) = reason is WirelessEndReason.ReconnectFailed &&
        !reason.needsPairing && reason.detail.contains("Service discovery failed", ignoreCase = true)

    fun retryAsListener(inbound: Boolean, reason: WirelessEndReason?) = inbound &&
        reason is WirelessEndReason.Failed && reason.step == WirelessStep.WIFI_NETWORK

    fun next(previous: Int, reason: WirelessEndReason?): Int? {
        val transient = when (reason) {
            is WirelessEndReason.Failed -> reason.step != WirelessStep.AUTH
            is WirelessEndReason.ReconnectFailed -> !reason.needsPairing && !discoveryFailed(reason)
            else -> false
        }
        return (previous + 1).takeIf { transient && it in 1..LIMIT }
    }
}
