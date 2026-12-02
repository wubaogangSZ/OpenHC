package io.github.gcbond.openhc.wireless

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.os.Handler
import android.os.SystemClock

/** Owned by the wireless worker. Even a cancelled reconnect must finish restoring the radio. */
@SuppressLint("MissingPermission")
internal class BluetoothRecovery(private val handler: Handler) {
    private var lastStart: Long? = null
    var running = false
        private set

    fun remainingSeconds(): Long = lastStart?.let {
        ((120_000L - (SystemClock.elapsedRealtime() - it)).coerceAtLeast(0) + 999) / 1000
    } ?: 0

    fun start(adapter: BluetoothAdapter, done: (Boolean) -> Unit) = cycle(
        { adapter.state }, BluetoothAdapter.STATE_ON, BluetoothAdapter.STATE_OFF, { adapter.disable() }, { adapter.enable() }, done)

    fun cycle(stateOf: () -> Int, on: Int, off: Int, disable: () -> Boolean, enable: () -> Boolean, done: (Boolean) -> Unit): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (running || !cooldownOver(lastStart, now)) return false
        try {
            if (stateOf() != on || !disable()) return false
        } catch (_: RuntimeException) { return false }
        lastStart = now
        running = true
        var enableSent = false
        var deadline = now + 15_000L
        fun finish(ok: Boolean) { running = false; done(ok) }
        fun poll() {
            try {
                val state = stateOf()
                if (!enableSent && state == off) {
                    enableSent = true
                    if (!enable()) { finish(false); return }
                    deadline = SystemClock.elapsedRealtime() + 15_000L
                } else if (enableSent && state == on) { finish(true); return }
                if (SystemClock.elapsedRealtime() >= deadline) {
                    if (!enableSent && state != on) enable()
                    finish(false); return
                }
                handler.postDelayed(::poll, 300L)
            } catch (_: RuntimeException) { finish(false) }
        }
        handler.postDelayed(::poll, 300L)
        return true
    }

    companion object {
        fun cooldownOver(last: Long?, now: Long) = last == null || now - last >= 120_000L
    }
}
