// 20261211-04        2026-12-11          新增重置蓝牙按钮
// Add 2026-12-11 20261211-04 新增重置蓝牙按钮 Begin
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

    /** 距离下一次允许重启蓝牙的秒数。 */
    fun remainingSeconds(): Long = lastStart?.let {
        ((120_000L - (SystemClock.elapsedRealtime() - it)).coerceAtLeast(0) + 999) / 1000
    } ?: 0

    /** 等待蓝牙关闭后再开启，完成时报告是否恢复。 */
    fun start(adapter: BluetoothAdapter, done: (Boolean) -> Unit) = cycle(
        { adapter.state }, BluetoothAdapter.STATE_ON, BluetoothAdapter.STATE_OFF, { adapter.disable() }, { adapter.enable() }, done)

    /** 轮询系统无线开关状态，重启不受会话停止影响。 */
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
        /** 结束轮询并回报蓝牙恢复结果。 */
        fun finish(ok: Boolean) { running = false; done(ok) }
        /** 按蓝牙真实状态推进关闭和重新开启。 */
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
        /** 两次手动重启至少间隔两分钟。 */
        fun cooldownOver(last: Long?, now: Long) = last == null || now - last >= 120_000L
    }
}
// Add 2026-12-11 20261211-04 新增重置蓝牙按钮 End
