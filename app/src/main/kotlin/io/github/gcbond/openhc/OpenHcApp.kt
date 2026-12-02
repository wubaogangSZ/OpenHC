//WBG            20261202-01        2026-12-02          恢复有线与无线回连互斥
package io.github.gcbond.openhc

import android.app.Application
import android.content.Context
import io.github.gcbond.openhc.connection.ConnectionController
import io.github.gcbond.openhc.connection.Phase
import io.github.gcbond.openhc.settings.DiagnosticLog
import io.github.gcbond.openhc.startup.BootStart
import io.github.gcbond.openhc.startup.ProjectionSurfacer
import io.github.gcbond.openhc.wireless.LePairingNames
import io.github.gcbond.openhc.wireless.WirelessController

class OpenHcApp : Application() {
    private val sessionPrefs by lazy { getSharedPreferences("session_control", MODE_PRIVATE) }
    internal var explicitlyExited: Boolean
        get() = sessionPrefs.getBoolean("exited", false)
        set(value) { sessionPrefs.edit().putBoolean("exited", value).apply() }

    internal fun exitSession() {
        explicitlyExited = true
        wireless.stop(forExit = true)
        connection.stop()
    }

    /**
     * 安卓 4.1～4.4 要先装 MultiDex 才能加载第二个 dex（方法数超过 64K）。
     * 5.0 起系统自带多 dex，[MultiDex.install] 内部会自己跳过。
     */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        androidx.multidex.MultiDex.install(this)
    }

    /** 有线投屏的总调度，进程内唯一。 */
    val connection: ConnectionController by lazy { ConnectionController(this) }

    private val wirelessLazy = lazy {
        WirelessController(
            this,
            // Add By WBG 2026-12-02 20261202-01 恢复有线与无线回连互斥 Begin
            wiredActive = { connection.state.value.active },
            wiredWaitingForPhone = {
                connection.state.value.phase in WIRED_WAITING_PHASES && !BootStart.phonePlugged(this)
            },
            stopWiredWaiting = { connection.stop() },
            resumeWiredWaiting = { connection.start() },
            phoneOnCable = { BootStart.phonePlugged(this) },
            // Add By WBG 2026-12-02 20261202-01 恢复有线与无线回连互斥 End
        ).also { controller ->
            controller.addHostListener { surfacer.onStateChanged() }
        }
    }

    /** 无线投屏的总调度，进程内唯一；和有线互斥（有线在进行时不开始）。 */
    val wireless: WirelessController by wirelessLazy

    /** 无线调度已经建了才返回它：只想看一眼状态时不为此去建。 */
    internal val wirelessIfCreated: WirelessController? get() = if (wirelessLazy.isInitialized()) wireless else null

    /** 本应用有没有界面在前台。 */
    internal val uiVisibility = UiVisibility()

    /** 开机静默连接：手机连上时把界面带到前台（静默关着时什么都不做）。 */
    private val surfacer by lazy { ProjectionSurfacer(this) }

    override fun onCreate() {
        super.onCreate()
        if (!sessionPrefs.getBoolean("wireless_only_boot_v1", false)) {
            BootStart.setEnabled(this, true)
            BootStart.setSilent(this, false)
            io.github.gcbond.openhc.settings.WirelessPreferences(this).connectOnBluetooth = true
            sessionPrefs.edit().putBoolean("wireless_only_boot_v1", true).apply()
        }
        // 诊断日志要尽早初始化：后面各层的连接日志都往这个文件里写。
        DiagnosticLog.init(this)
        io.github.gcbond.openhc.settings.CrashEvidence.install(filesDir) { DiagnosticLog.log("OpenHC-Crash", it) }
        DiagnosticLog.log("OpenHC-Process", "启动 pid=${android.os.Process.myPid()} API=${android.os.Build.VERSION.SDK_INT}")
        registerActivityLifecycleCallbacks(uiVisibility)
        // 有线开始时无线让出等回连，有线结束后无线再回到等待。
        connection.addHostListener {
            wireless.onWiredChanged()
            surfacer.onStateChanged()
        }
        // 「补全手机蓝牙配对」上次没改回去的车机蓝牙名称（进程中途没了）：现在改回去，蓝牙关着就等它打开。
        LePairingNames.restoreIfNeeded(this, "应用启动")
    }

    private companion object {
        /** 有线还没接上手机的阶段：准备中、等插线。 */
        val WIRED_WAITING_PHASES = setOf(Phase.PREPARING, Phase.WAITING_FOR_PHONE)
    }
}
