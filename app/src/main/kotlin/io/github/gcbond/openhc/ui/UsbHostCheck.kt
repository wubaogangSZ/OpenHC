package io.github.gcbond.openhc.ui

import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import io.github.gcbond.openhc.platform.usb.HuaweiPhone
import io.github.gcbond.openhc.platform.usb.UsbDescriber
import io.github.gcbond.openhc.settings.DiagnosticLog
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal object UsbHostCheck {
    fun show(context: Context) {
        val app = context.applicationContext
        val dialog = AlertDialog.Builder(context).setTitle("USB 有线诊断")
            .setMessage("正在读取 USB Host 设备…").setPositiveButton("结束", null).create()
        val main = Handler(Looper.getMainLooper())
        val worker = Executors.newSingleThreadScheduledExecutor()
        var previous: String? = null
        dialog.setOnDismissListener { worker.shutdownNow() }
        dialog.show()
        worker.scheduleWithFixedDelay({
            val report = try { snapshot(app) }
                catch (e: RuntimeException) { "系统读取失败：${e.javaClass.simpleName}" }
                catch (e: LinkageError) { "系统缺少 USB 接口：${e.javaClass.simpleName}" }
            if (previous != report && !worker.isShutdown) {
                previous = report
                DiagnosticLog.log("OpenHC-USB检查", report)
                main.post { if (dialog.isShowing) dialog.setMessage("请在此页插拔设备，每秒检查一次，变化自动记入日志。\n\n$report") }
            }
        }, 0, 1, TimeUnit.SECONDS)
    }

    private fun snapshot(app: Context): String = buildString {
        val declared = app.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
        appendLine("系统声明 USB Host：${if (declared) "是" else "否"}")
        val manager = app.getSystemService(Context.USB_SERVICE) as? UsbManager
        if (manager == null) { append("无法取得系统 USB 服务"); return@buildString }
        val devices = manager.deviceList.values.sortedBy { it.deviceId }
        append("应用可见设备：${devices.size}")
        for (device in devices) {
            append("\n\nVID:PID %04X:%04X".format(Locale.ROOT, device.vendorId, device.productId))
            try {
                val d = UsbDescriber.describe(device)
                append(" · ${HuaweiPhone.classify(d).name}")
                append("\n接口（类/子类/协议）：" + d.interfaces.joinToString("，") { "${it.interfaceClass}/${it.interfaceSubclass}/${it.interfaceProtocol}" })
                append("\n本应用 USB 授权：${if (manager.hasPermission(device)) "有" else "无"}")
            } catch (e: RuntimeException) { append("\n设备详情读取失败：${e.javaClass.simpleName}") }
        }
    }
}
