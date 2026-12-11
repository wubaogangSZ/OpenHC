// 20261211-01        2026-12-11          移植可用分支无线连接
package io.github.gcbond.openhc.platform.wifi

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.Context
// Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.net.NetworkInfo
import android.net.wifi.p2p.WifiP2pInfo
// Add 2026-12-11 20261211-01 移植可用分支无线连接 End
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
// Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
import io.github.gcbond.openhc.core.nearby.WifiChannels
import java.lang.reflect.InvocationTargetException
// Add 2026-12-11 20261211-01 移植可用分支无线连接 End
import java.lang.reflect.Method
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.SocketException
import java.security.SecureRandom
import java.util.Collections
import kotlin.random.asKotlinRandom

/** 建好的直连组，全部原样写进给手机的连接串。toString 不含组名和口令。 */
class DirectGroup(
    /** 组主在直连网卡上的 IPv4（一般是 192.168.49.1），手机连它。 */
    val localIp: String,
    /** 组名（`DIRECT-` 开头）。 */
    val networkName: String,
    /** 组主 MAC，写进连接串 BSSID 的位置。 */
    val ownerMac: String,
    /** WPA2-PSK 口令。 */
    val passphrase: String,
    /** 组的频率：安卓 10 起是系统交回的真实值，安卓 6～9 是指定的信道（见 [frequencyReadBack]）。 */
    val frequencyMhz: Int,
    val interfaceName: String,
    val macSource: DirectMacSource,
    /** 按哪个频率申请的；null 表示没指定、由系统定。 */
    val requestedMhz: Int?,
    /** [frequencyMhz] 是系统交回的真实值；false 时是指定的信道（安卓 6～9 读不回组的频率）。 */
    val frequencyReadBack: Boolean = true,
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
    val manualFrequency: Boolean = false,
) {
    /** 频率从哪来，一句话（日志用）。 */
    val frequencySource: String get() = if (manualFrequency) "手动测试值，未经验证" else if (frequencyReadBack) "系统交回的真实频率" else "指定的信道（这版系统读不回组的实际频率）"
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 End

    override fun toString() =
        "DirectGroup($localIp，$frequencyMhz MHz（申请 ${requestedMhz ?: "由系统定"}，$frequencySource），网卡 $interfaceName，" +
            "组主 MAC ${MacText.mask(ownerMac)}（${macSource.label}），组名与口令不显示)"
}

/** 直连组的事件，都在 [WifiDirectGroupOwner] 的工作线程上回调。 */
interface DirectGroupEvents {
    /** 组建好了，[group] 是实际信息。 */
    fun onReady(group: DirectGroup)

    /** 没建成。 */
    fun onFailed(message: String)

    /** 建好以后组没了。 */
    fun onLost(message: String)
}

/**
 * 车机建 WiFi 直连组、自己当组主。用法同 [LocalHotspotHandle]：[start] 开始建，[stop] 拆掉；每次连接新建一个，用完即弃。
 * 手机作为组成员加入，车机自己连着的 WiFi 不断。
 *
 * 手机要知道组在哪个频率，所以组的频率必须是确定的：
 * - 安卓 10 起：按公开接口指定组名、口令和频率建组，建好后读回实际频率。
 * - 安卓 6～9：没有公开的指定频率的接口，先用系统内部的「设直连信道」接口指定工作信道（见 [LegacyP2pChannels]），
 *   再按老接口建组，组名和口令由系统生成；这两个版本读不回组的频率，按指定的信道报给手机。有的车机系统不认这个接口，
 *   建组时明说没建成。指定的信道在拆组后设回不限制。
 *
 * - 建之前先拆掉残留的组（进程被杀后系统可能还留着上次的组），并确认拆干净；
 * - 依次试频率（安卓 10 起按 [DirectGroupRules.plan]，安卓 6～9 按 [DirectGroupRules.pinnedPlan]）：系统拒绝、
 *   或申请后 [GROUP_WAIT_MS] 内组没建好，就拆掉换下一个；
 * - 建好后从系统读回组名、口令、网卡名（安卓 10 起还有实际频率），再读网卡上的 IPv4 和硬件地址（组主 MAC）；
 * - 组在期间按住车机的蜂窝网络请求：有自带 4G 的车机，手机关热点时车机的默认网络会切到 4G，之后 4G 退到后台，
 *   30 秒后系统会清掉当时建的连接，直连上的投屏连接也在内；按住 4G 就不会退到后台（HC 助手在比亚迪车机上实测过）；
 * - 建好后每 [WATCH_MS] 查一次组还在不在，没了报 [DirectGroupEvents.onLost]。
 *
 * 权限：安卓 12 及以下要精确位置（无线本来就要），13 起要「附近的 WiFi 设备」，由调用方在开始前确认；没有时系统抛异常，
 * 按没建成报。
 * 线程：自己的工作线程；系统回调和 [DirectGroupEvents] 都在这条线程上。
 */
@SuppressLint("MissingPermission")
class WifiDirectGroupOwner(
    context: Context,
    private val events: DirectGroupEvents,
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
    private val testChannel: Int = 0,
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
    private val log: (String) -> Unit,
) : LocalHotspotHandle {
    private val app: Context = context.applicationContext ?: context
    private val thread = HandlerThread("OpenHC-Direct").also { it.start() }
    private val handler = Handler(thread.looper)
    private val random = SecureRandom().asKotlinRandom()

    // ---------------------------------------------------------------- 以下只在工作线程上访问

    // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
    private enum class Stage { IDLE, CLEARING, CREATING, WAITING_GROUP, RECOVERING, READY, ENDED }
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 End

    private var stage = Stage.IDLE
    private var stopped = false
    private var manager: WifiP2pManager? = null
    private var channel: WifiP2pManager.Channel? = null
    private var plan: List<Int?> = emptyList()
    private var index = 0
    private var requested: Int? = null
    private var name = ""
    private var pass = ""
    private var deadline = 0L

    /** 安卓 6～9 上本次指定过直连信道，拆组后要设回不限制。 */
    private var pinned = false

    /** 安卓 6～9：等系统回话的那次「指定信道」的序号；系统的直连没开时不回话，到点按没建成报。 */
    private var pinRequest = 0
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
    private var releaseHeldNetwork: (() -> Unit)? = null
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
    private val poll = Runnable { pollGroup() }
    private val watch = Runnable { watchGroup() }

    /** 建好的组：盯组时读不到组信息，就按它的网卡和地址确认组还在不在。 */
    private var built: DirectGroup? = null

    /** 「读不到组信息、按网卡地址确认」已经记过一笔。 */
    private var hiddenInfoNoted = false
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
    private var radioProbe: Pair<String, String>? = null
    private var radioReading: Pair<Int, String>? = null
    private var lastReadiness = ""
    private var radioDeadline: Long? = null
    private var notedSlowGroup = false
    private var triedRecovery = false
    private var releasedStation: WifiManager? = null
    private var observing = false
    private var lastBroadcast = "尚无系统广播"
    private val observer = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        /** 只记录 P2P 状态变化，供旧系统建组诊断。 */
        override fun onReceive(context: Context, intent: Intent) {
            if (stopped) return
            val state = when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> "P2P 服务=" + when (intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)) {
                    WifiP2pManager.WIFI_P2P_STATE_ENABLED -> "已启用"
                    WifiP2pManager.WIFI_P2P_STATE_DISABLED -> "已禁用"
                    else -> "未知"
                }
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    val network = intent.getParcelableExtra<NetworkInfo>(WifiP2pManager.EXTRA_NETWORK_INFO)
                    val info = intent.getParcelableExtra<WifiP2pInfo>(WifiP2pManager.EXTRA_WIFI_P2P_INFO)
                    "连接=${network?.detailedState}，组=${info?.groupFormed}，组主=${info?.isGroupOwner}"
                }
                else -> return
            }
            if (lastBroadcast != state) log("系统广播（$stage）：$state")
            lastBroadcast = state
        }
    }
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 End

    override fun start() {
        handler.post { begin() }
    }

    override fun stop() {
        handler.post { end() }
    }

    private fun begin() {
        if (stopped || stage != Stage.IDLE) return
        val m = app.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager ?: return fail("这台车机没有 WiFi 直连服务")
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
        try {
            val filter = IntentFilter(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION).apply { addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION) }
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(observer, filter, null, handler, Context.RECEIVER_NOT_EXPORTED)
            else app.registerReceiver(observer, filter, null, handler)
            observing = true
        } catch (e: RuntimeException) { log("无法订阅 P2P 系统事件：${e.javaClass.simpleName}") }
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
        val ch = try {
            m.initialize(app, thread.looper) { if (!stopped) lose("系统的 WiFi 直连服务断开了") }
        } catch (e: RuntimeException) {
            return fail("连不上系统的 WiFi 直连服务：${describe(e)}")
        } ?: return fail("连不上系统的 WiFi 直连服务")
        manager = m
        channel = ch
        deadline = now() + WIFI_ON_WAIT_MS
        waitWifiOn()
    }

    /**
     * 建组要车机 WiFi 开着。这台车开过本地热点后 WiFi 会被关掉、停热点一两秒后才回来，所以关着时先等一会儿；
     * 到点还关着就明说，不让每个频率挨个被拒。
     */
    private fun waitWifiOn() {
        if (stopped || stage != Stage.IDLE) return
        val on = wifiEnabled()
        if (!on && now() < deadline) {
            handler.postDelayed({ waitWifiOn() }, POLL_MS)
            return
        }
        if (!on) return fail("车机 WiFi 关着，建不了直连组（等了 ${WIFI_ON_WAIT_MS / 1000} 秒也没开）")
        val station = stationFrequency()
        plan = if (legacy) DirectGroupRules.pinnedPlan(station, fiveGhzSupported()) else DirectGroupRules.plan(station)
        log(
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
            "开始建直连组：车机 WiFi ${if (station > 0) "连在 $station MHz" else "已开启，关联频率未知"}，" +
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
                "依次试 ${plan.joinToString("、") { it?.let { mhz -> "$mhz" } ?: "由系统定" }}" +
                if (legacy) "（安卓 6～9：先用系统内部接口指定信道再建组）" else "",
        )
        stage = Stage.CLEARING
        groupInfo { group ->
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
            if (stopped || stage != Stage.CLEARING) return@groupInfo
            if (group == null) { log("建组前检查：未发现旧组"); return@groupInfo prepareStation() }
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
            log("先拆掉残留的直连组（${if (group.isGroupOwner) "本机是组主" else "本机是组成员"}）")
            deadline = now() + CLEAR_WAIT_MS
            removeGroup { waitCleared() }
        }
    }

    private fun waitCleared() {
        if (stopped || stage != Stage.CLEARING) return
        groupInfo { group ->
            when {
                // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
                stopped || stage != Stage.CLEARING -> return@groupInfo
                group == null -> { log("已确认旧组消失，开始新建组"); prepareStation() }
                now() < deadline -> handler.postDelayed({ waitCleared() }, POLL_MS)
                else -> {
                    fail("旧组在 ${CLEAR_WAIT_MS / 1000} 秒内仍存在，没有叠加新建组请求")
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    /** 老车机先解除普通 WiFi 关联，结束直连后恢复。 */
    private fun prepareStation() {
        val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        /** 当前普通 WiFi 是否完成关联。 */
        fun associated() = runCatching { wifi?.connectionInfo?.supplicantState == android.net.wifi.SupplicantState.COMPLETED }.getOrDefault(false)
        if (wifi == null || !DirectGroupRules.releaseStationBeforeGroup(Build.VERSION.SDK_INT, Build.MODEL, associated())) return attempt(0)
        if (!runCatching { wifi.disconnect() }.getOrDefault(false)) {
            log("系统拒绝暂离普通 WiFi，继续按原方式建组")
            return attempt(0)
        }
        releasedStation = wifi
        log("暂离普通 WiFi，保留无线模块，等待直连建组")
        val until = now() + 3000L
        /** 等待普通 WiFi 解除关联后开始建组。 */
        fun check() {
            if (stopped || stage != Stage.CLEARING) return
            val linked = associated()
            if (linked && now() < until) handler.postDelayed(::check, POLL_MS)
            else {
                log(if (linked) "普通 WiFi 仍关联，按原方式建组" else "普通 WiFi 已解除关联，开始建组")
                attempt(0)
            }
        }
        check()
                // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
    }

    private fun attempt(i: Int) {
        if (stopped) return
        if (i >= plan.size) return fail("试过的频率都没建成直连组（经过见日志）")
        val m = manager ?: return fail("WiFi 直连服务没了")
        val ch = channel ?: return fail("WiFi 直连服务没了")
        index = i
        val frequency = plan[i]
        requested = frequency
        stage = Stage.CREATING
        if (legacy) {
            // 组名和口令由系统生成，建好后读回。
            name = ""
            pass = ""
            attemptPinned(m, ch, frequency)
        } else {
            name = DirectGroupRules.networkName(random)
            pass = DirectGroupRules.passphrase(random)
            attemptConfigured(m, ch, i, frequency)
        }
    }

    /** 安卓 10 起：按配置建组（指定组名、口令和频率；[frequency] 为 null 时交给系统定）。 */
    @TargetApi(Build.VERSION_CODES.Q)
    private fun attemptConfigured(m: WifiP2pManager, ch: WifiP2pManager.Channel, i: Int, frequency: Int?) {
        val listener = object : WifiP2pManager.ActionListener {
            override fun onSuccess() = onCreateAccepted()

            override fun onFailure(reason: Int) = onCreateRejected(reason)
        }
        try {
            if (frequency == null) {
                m.createGroup(ch, listener)
            } else {
                m.createGroup(ch, config(frequency), listener)
            }
        } catch (e: SecurityException) {
            fail("没有建直连组的权限（安卓 12 及以下要精确位置，13 起要附近的 WiFi 设备）：${describe(e)}")
        } catch (e: IllegalArgumentException) {
            log("按 ${label(frequency)} 的配置建不起来（${describe(e)}），换下一个")
            next()
        } catch (e: IllegalStateException) {
            log("按 ${label(frequency)} 的配置建不起来（${describe(e)}），换下一个")
            next()
        } catch (e: NoSuchMethodError) {
            // 有的系统少了按配置建组的接口：直接交给系统定。
            log("这台车机的系统不支持按指定频率建组（${describe(e)}），改为交给系统定")
            plan = plan.take(i) + listOf<Int?>(null)
            handler.post { attempt(i) }
        }
    }

    /**
     * 安卓 6～9：先指定工作信道，系统收下后再按老接口建组。指定不了（系统没有这个接口、调用出错）就不再试别的信道，
     * 直接按没建成报：换信道也是同一个接口。系统拒绝某个信道则换下一个。
     */
    private fun attemptPinned(m: WifiP2pManager, ch: WifiP2pManager.Channel, frequency: Int?) {
        val number = frequency?.let(WifiChannels::channelOf)
        if (number == null) {
            log("${label(frequency)} 换不成信道号，跳过")
            return next()
        }
        val request = ++pinRequest
        val problem = LegacyP2pChannels.set(
            m,
            ch,
            number,
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    if (stopped || stage != Stage.CREATING || request != pinRequest) return
                    pinRequest++
                    log("直连工作信道指定为 $number（${frequency} MHz）：系统收下了，建组")
                    createLegacy(m, ch)
                }

                override fun onFailure(reason: Int) {
                    if (stopped || stage != Stage.CREATING || request != pinRequest) return
                    pinRequest++
                    log("指定直连工作信道 $number（${frequency} MHz）被系统拒绝（${reasonText(reason)}），换下一个")
                    next()
                }
            },
        )
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
        if (problem != null && Build.VERSION.SDK_INT < 21) {
            log("系统不能指定直连信道，改用系统默认信道；建组后核对实际频率")
            requested = null
            index = plan.lastIndex
            createLegacy(m, ch)
            return
        }
        if (problem != null) return fail("系统不能指定直连信道（$problem）")
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
        // 设置已经发给系统：不论结果如何，收尾时都设回不限制。系统里直连没开时，这个设置不回话（成功失败都不回）。
        pinned = true
        handler.postDelayed({
            if (stopped || stage != Stage.CREATING || request != pinRequest) return@postDelayed
            pinRequest++
            fail("指定直连信道 ${PIN_WAIT_MS / 1000} 秒没有回话（车机的 WiFi 直连多半没开），用不了直连，请改回「车机开热点」")
        }, PIN_WAIT_MS)
    }

    private fun createLegacy(m: WifiP2pManager, ch: WifiP2pManager.Channel) {
        try {
            m.createGroup(
                ch,
                object : WifiP2pManager.ActionListener {
                    override fun onSuccess() = onCreateAccepted()

                    override fun onFailure(reason: Int) = onCreateRejected(reason)
                },
            )
        } catch (e: SecurityException) {
            fail("没有建直连组的权限：${describe(e)}")
        } catch (e: RuntimeException) {
            log("按 ${label(requested)} 建组出错（${describe(e)}），换下一个")
            next()
        }
    }

    /** 安卓 10 起：指定组名、口令和频率。 */
    @TargetApi(Build.VERSION_CODES.Q)
    private fun config(frequency: Int): WifiP2pConfig = WifiP2pConfig.Builder()
        .setNetworkName(name)
        .setPassphrase(pass)
        .setGroupOperatingFrequency(frequency)
        .build()

    private fun onCreateAccepted() {
        if (stopped || stage != Stage.CREATING) return
        log("按 ${label(requested)} 申请建组：系统收下了，等组建好")
        stage = Stage.WAITING_GROUP
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
        radioProbe = null
        radioReading = null
        lastReadiness = ""
        radioDeadline = null
        notedSlowGroup = false
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
        deadline = now() + GROUP_WAIT_MS
        pollGroup()
    }

    private fun onCreateRejected(reason: Int) {
        if (stopped || stage != Stage.CREATING) return
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
        if (reason == WifiP2pManager.BUSY && index == plan.lastIndex && recoverNegotiation("系统忙")) return
        log("按 ${label(requested)} 建组被系统拒绝（${reasonText(reason)}），换下一个")
        next()
    }

    /** 清除未完成协商和残组，最多重建一次。 */
    private fun recoverNegotiation(cause: String): Boolean {
        if (triedRecovery || Build.VERSION.SDK_INT != 17 || !Build.MODEL.equals("AC822X", true)) return false
        val m = manager ?: return false
        val ch = channel ?: return false
        triedRecovery = true
        stage = Stage.RECOVERING
        /** 确认这次残组恢复尚未停止。 */
        fun active() = !stopped && stage == Stage.RECOVERING
        val timeout = Runnable { if (active()) fail("$cause；直连清理未在限定时间内完成") }
        handler.postDelayed(timeout, 4000L)
        /** 确认旧组已经释放，再重建一次。 */
        fun checkCleared() {
            if (!active()) return
            groupInfo { group ->
                if (!active()) return@groupInfo
                if (group == null) {
                    handler.removeCallbacks(timeout)
                    log("直连清理后未发现旧组，原会话重新建组一次")
                    attempt(0)
                } else handler.postDelayed(::checkCleared, POLL_MS)
            }
        }
        log("$cause，开始一次有时限的直连清理，不重启无线模块")
        groupInfo { group ->
            if (!active()) return@groupInfo
            val cb = object : WifiP2pManager.ActionListener {
                override fun onSuccess() { if (active()) handler.postDelayed(::checkCleared, 500L) }
                override fun onFailure(reason: Int) { if (active()) fail("$cause；直连清理被拒绝（${reasonText(reason)}）") }
            }
            try {
                if (group == null) m.cancelConnect(ch, cb) else m.removeGroup(ch, cb)
            } catch (e: RuntimeException) { if (active()) fail("$cause；直连清理异常：${describe(e)}") }
        }
        return true
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
    }

    private fun next() {
        val nextIndex = index + 1
        handler.postDelayed({ attempt(nextIndex) }, RETRY_GAP_MS)
    }

    private fun pollGroup() {
        if (stopped || stage != Stage.WAITING_GROUP) return
        groupInfo { group ->
            if (stopped || stage != Stage.WAITING_GROUP) return@groupInfo
            val iface = group?.`interface`?.takeIf { it.isNotEmpty() }
            val ip = iface?.let(::ipv4Of)
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
            var frequency = if (legacy) requested ?: group?.let(::legacyGroupFrequency) ?: 0 else group?.let(::groupFrequency) ?: 0
            if (frequency == 0 && legacy && group?.isGroupOwner == true && iface != null) {
                val key = iface to group.networkName.orEmpty()
                if (radioProbe != key) {
                    radioProbe = key
                    radioReading = null
                    val attemptDeadline = deadline
                    kotlin.concurrent.thread(isDaemon = true, name = "OpenHC-GroupRadio") {
                        val result = LegacyGroupRadio.read(key.first, key.second)
                        handler.post {
                            if (!stopped && stage == Stage.WAITING_GROUP && deadline == attemptDeadline && radioProbe == key) {
                                radioReading = result
                                if (result != null) log("直连频率：${result.first} MHz（${result.second}，网卡 $iface）")
                            }
                        }
                    }
                }
                frequency = radioReading?.first ?: 0
            }
            val readiness = "组=${group != null}，组主=${group?.isGroupOwner == true}，网卡=${iface ?: "未知"}，IPv4=${ip ?: "未知"}，频率=${frequency.takeIf { it > 0 }?.let { "$it MHz" } ?: "未知"}"
            if (readiness != lastReadiness) { log("直连就绪检查：$readiness"); lastReadiness = readiness }
            val hasGroupAddress = group != null && group.isGroupOwner && iface != null && ip != null
            if (!hasGroupAddress) radioDeadline = null
            if (group != null && group.isGroupOwner && iface != null && ip != null) {
                if (frequency > 0) return@groupInfo ready(group, iface, ip, frequency)
                val until = radioDeadline ?: (now() + DirectGroupRules.RADIO_WAIT_MS).also { radioDeadline = it }
                val manual = DirectGroupRules.manualFallbackMhz(testChannel, frequency, now() >= until)
                if (manual != null) {
                    log("无法读取实际频率，向手机上报手动信道 $testChannel（$manual MHz，未经验证）；不改变组的工作信道")
                    return@groupInfo ready(group, iface, ip, manual, manualFrequency = true)
                }
            }
            if (!hasGroupAddress && !notedSlowGroup && now() >= deadline - GROUP_WAIT_MS + 5_000L) {
                notedSlowGroup = true
                log("建组已等 5 秒，继续等待系统返回组主、网卡和地址（上限 ${GROUP_WAIT_MS / 1000} 秒）")
            }
            if (now() < (radioDeadline ?: deadline)) {
                handler.postDelayed(poll, POLL_MS)
                return@groupInfo
            }
            log(
                (if (hasGroupAddress) "直连组已有地址，读取频率超时" else "按 ${label(requested)} 建组等待超时") +
                    "（$readiness），收尾或尝试下一信道",
            )
            stage = Stage.CREATING
            if (group == null && index == plan.lastIndex && recoverNegotiation("直连建组超时")) return@groupInfo
            if (index == plan.lastIndex) return@groupInfo fail("直连参数未就绪：$readiness；最近系统事件：$lastBroadcast")
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
            removeGroup { next() }
        }
    }

    @TargetApi(Build.VERSION_CODES.Q)
    private fun groupFrequency(group: WifiP2pGroup): Int = group.frequency

    // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
    /** 按旧系统接口、扫描结果和网卡状态回读频率。 */
    private fun legacyGroupFrequency(group: WifiP2pGroup): Int {
        val reported = runCatching { group.javaClass.getMethod("getFrequency").invoke(group) as Int }.getOrDefault(0)
        if (LocalHotspotRules.isWifiChannelFrequency(reported)) return reported
        val macs = listOfNotNull(MacText.of(hardwareAddress(group.`interface` ?: return 0)), MacText.normalize(group.owner?.deviceAddress))
        val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return 0
        return runCatching { wifi.scanResults.firstOrNull { it.SSID == group.networkName && macs.any { mac -> mac.equals(it.BSSID, true) } }?.frequency }.getOrNull()?.takeIf(LocalHotspotRules::isWifiChannelFrequency) ?: 0
    }

    private fun ready(group: WifiP2pGroup, iface: String, ip: String, frequency: Int, manualFrequency: Boolean = false) {
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
        val passphrase = group.passphrase?.takeIf { it.isNotEmpty() } ?: pass
        val networkName = group.networkName?.takeIf { it.isNotEmpty() } ?: name
        if (passphrase.isEmpty() || networkName.isEmpty()) return fail("读不到直连组的组名或口令，手机加不进来")
        if (!LocalHotspotRules.isWifiChannelFrequency(frequency)) {
            return fail("直连组建在 $frequency MHz，不是 2.4 / 5 GHz 的信道，手机按这套连接方式连不上")
        }
        val interfaceMac = hardwareAddress(iface)
        val linkLocal = InterfaceAddresses.linkLocalMac(iface)
        val ownerAddress = group.owner?.deviceAddress
        val (mac, source) = DirectGroupRules.pickOwnerMac(interfaceMac, ownerAddress, linkLocal)
        log(
            "组主 MAC 的来源：直连网卡 $iface 的硬件地址 ${MacText.mask(MacText.of(interfaceMac) ?: "读不到")}，" +
                "由它的 IPv6 链路本地地址反推 ${MacText.mask(linkLocal ?: "推不出")}，" +
                "组信息里的组主地址 ${MacText.mask(MacText.normalize(ownerAddress) ?: ownerAddress ?: "读不到")}；用 ${source.label}",
        )
        InterfaceAddresses.crossCheck(MacText.of(interfaceMac), linkLocal)?.let(log)
        if (source == DirectMacSource.PLACEHOLDER) log("读不到直连网卡的真实 MAC，连接串里的组主 MAC 用占位值（手机认不出组，不会加入）")
        stage = Stage.READY
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
        if (Build.VERSION.SDK_INT >= 21) holdCellular()
        val group = DirectGroup(ip, networkName, mac, passphrase, frequency, iface, source, requested, frequencyReadBack = !manualFrequency && (!legacy || requested == null), manualFrequency = manualFrequency)
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
        built = group
        log("直连组建好了：$group" + if (requested != null && requested != frequency) "；实际频率和申请的不一样" else "")
        if (!stopped) events.onReady(group)
        handler.postDelayed(watch, WATCH_MS)
    }

    private fun watchGroup() {
        if (stopped || stage != Stage.READY) return
        groupInfo { group ->
            if (stopped || stage != Stage.READY) return@groupInfo
            if (group != null || stillOnInterface()) handler.postDelayed(watch, WATCH_MS) else lose("直连组没了")
        }
    }

    /**
     * 读不到组信息时，组主的地址还在直连网卡上就当组还在。安卓 10 起读组信息要定位权限，定位是「仅使用期间允许」时，
     * 应用离开前台 30 秒后系统就不再给，读到的也是空，这时组其实还在（切到别的应用 30 秒左右就会遇到）。
     */
    private fun stillOnInterface(): Boolean {
        val group = built ?: return false
        if (ipv4Of(group.interfaceName) != group.localIp) return false
        if (!hiddenInfoNoted) {
            hiddenInfoNoted = true
            log("读不到直连组信息（应用在后台时系统不给），组主地址还在 ${group.interfaceName} 上，当作组还在")
        }
        return true
    }

    private fun end() {
        if (stopped) return
        stopped = true
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
        if (observing) { app.unregisterReceiver(observer); observing = false }
        stage = Stage.ENDED
        handler.removeCallbacksAndMessages(null)
        releaseHeldNetwork?.invoke()
        releaseHeldNetwork = null
        val m = manager
        val ch = channel
        if (m == null || ch == null) {
            thread.quit()
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
            return
        }
        log("拆掉直连组")
        var finished = false
        // 系统回话和超时谁先到谁收尾，只收一次。
        val finish = Runnable {
            if (finished) return@Runnable
            finished = true
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
            releasedStation?.let { wifi ->
                @Suppress("DEPRECATION")
                val accepted = runCatching { wifi.isWifiEnabled && wifi.reconnect() }.getOrDefault(false)
                log("结束直连，恢复普通 WiFi 的请求已接受=$accepted")
                releasedStation = null
            }
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                try {
                    ch.close()
                } catch (e: RuntimeException) {
                    // 关不掉也无妨：进程退出时系统会清掉。
                }
            }
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
            thread.quit()
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
        }
        // 拆完组再把指定过的信道设回不限制（没指定过就直接收尾）。
        var removed = false
        val afterRemove = Runnable {
            if (removed) return@Runnable
            removed = true
            if (pinned) unpin(m, ch) { handler.post(finish) } else finish.run()
        }
        handler.postDelayed(finish, if (pinned) UNPIN_WAIT_MS else REMOVE_WAIT_MS)
        try {
            m.removeGroup(
                ch,
                object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
                        log("收尾：系统接受拆组请求")
                        handler.post(afterRemove)
                    }

                    override fun onFailure(reason: Int) {
                        log("收尾：拆组请求失败（${reasonText(reason)}）")
                        // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
                        handler.post(afterRemove)
                    }
                },
            )
        } catch (e: RuntimeException) {
            afterRemove.run()
        }
    }

    /** 把安卓 6～9 上指定的直连工作信道设回 0（不限制），免得车机上别的直连功能只能用这一个信道。 */
    private fun unpin(m: WifiP2pManager, ch: WifiP2pManager.Channel, then: () -> Unit) {
        pinned = false
        val problem = LegacyP2pChannels.set(
            m,
            ch,
            0,
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    log("直连工作信道已设回不限制")
                    then()
                }

                override fun onFailure(reason: Int) {
                    log("直连工作信道没能设回不限制（${reasonText(reason)}）：车机 WiFi 重开后会恢复")
                    then()
                }
            },
        )
        if (problem != null) {
            log("直连工作信道没能设回不限制（$problem）：车机 WiFi 重开后会恢复")
            then()
        }
    }

    private fun fail(message: String) {
        if (stage == Stage.ENDED) return
        stage = Stage.ENDED
        handler.removeCallbacks(poll)
        handler.removeCallbacks(watch)
        log("直连组没建成：$message")
        if (!stopped) events.onFailed(message)
    }

    private fun lose(message: String) {
        if (stage != Stage.READY) return fail(message)
        stage = Stage.ENDED
        handler.removeCallbacks(watch)
        log(message)
        if (!stopped) events.onLost(message)
    }

    // ---------------------------------------------------------------- 系统调用的小包装

    private fun groupInfo(then: (WifiP2pGroup?) -> Unit) {
        val m = manager ?: return then(null)
        val ch = channel ?: return then(null)
        try {
            m.requestGroupInfo(ch) { group -> then(group) }
        } catch (e: SecurityException) {
            fail("没有读直连组信息的权限：${describe(e)}")
        } catch (e: RuntimeException) {
            fail("读不到直连组信息：${describe(e)}")
        }
    }

    private fun removeGroup(then: () -> Unit) {
        val m = manager ?: return then()
        val ch = channel ?: return then()
        try {
            m.removeGroup(
                ch,
                object : WifiP2pManager.ActionListener {
                    // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
                    override fun onSuccess() { log("系统接受移除组请求"); then() }

                    override fun onFailure(reason: Int) { log("移除组请求失败（${reasonText(reason)}）"); then() }
                },
            )
        } catch (e: RuntimeException) {
            log("移除组调用失败：${e.javaClass.simpleName}")
                    // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
            then()
        }
    }

    /**
     * 按住车机的蜂窝网络请求，直到组拆掉。没有蜂窝网络的车机上请求一直等着，不影响什么。
     * 要「改网络状态」权限（普通权限，清单里声明即可）。
     */
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
    private fun holdCellular() {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
        val callback = object : ConnectivityManager.NetworkCallback() {}
        try {
            cm.requestNetwork(
                NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build(),
                callback,
            )
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
            releaseHeldNetwork = { runCatching { cm.unregisterNetworkCallback(callback) }; Unit }
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
            log("按住车机的蜂窝网络（免得 4G 退到后台后系统清掉直连上的连接）")
        } catch (e: SecurityException) {
            log("按不住车机的蜂窝网络（${describe(e)}）：有自带 4G 的车机上，直连可能在手机关热点约 30 秒后断开")
        } catch (e: RuntimeException) {
            log("按不住车机的蜂窝网络（${describe(e)}）")
        }
    }

    // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
    private fun fiveGhzSupported(): Boolean = try {
        Build.VERSION.SDK_INT >= 21 && (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.is5GHzBandSupported == true
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
    } catch (e: RuntimeException) {
        false
    }

    private fun wifiEnabled(): Boolean = try {
        (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.isWifiEnabled == true
    } catch (e: RuntimeException) {
        false
    }

    /** 车机作为终端正连着的 WiFi 的频率，没连为 0。 */
    @Suppress("DEPRECATION")
    private fun stationFrequency(): Int = try {
        val info = (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.connectionInfo
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
        if (info == null || info.ipAddress == 0 || Build.VERSION.SDK_INT < 21) 0 else info.frequency.coerceAtLeast(0)
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
    } catch (e: RuntimeException) {
        0
    }

    private fun ipv4Of(name: String): String? = try {
        NetworkInterface.getByName(name)?.inetAddresses?.let { Collections.list(it) }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
            ?.hostAddress
    } catch (e: SocketException) {
        null
    } catch (e: RuntimeException) {
        null
    }

    private fun hardwareAddress(name: String): ByteArray? = try {
        NetworkInterface.getByName(name)?.hardwareAddress
    } catch (e: SocketException) {
        null
    } catch (e: RuntimeException) {
        null
    }

    private fun label(frequency: Int?): String = frequency?.let { "$it MHz" } ?: "系统定的频率"

    private fun reasonText(reason: Int): String = when (reason) {
        WifiP2pManager.ERROR -> "内部错误"
        WifiP2pManager.P2P_UNSUPPORTED -> "不支持 WiFi 直连"
        WifiP2pManager.BUSY -> "忙"
        WifiP2pManager.NO_SERVICE_REQUESTS -> "没有服务请求"
        else -> "原因 $reason"
    }

    private fun describe(e: Throwable): String = e.javaClass.simpleName + (e.message?.let { "：$it" } ?: "")

    private fun now() = SystemClock.elapsedRealtime()

    private companion object {
        /** 安卓 6～9：组的频率只能靠指定信道定下来，读不回。 */
        val legacy: Boolean get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

        /** 车机 WiFi 关着时等它开的上限（停本地热点后一两秒才回来）。 */
        const val WIFI_ON_WAIT_MS = 3_000L

        /** 拆残留组后等它真的没了的上限。 */
        const val CLEAR_WAIT_MS = 3_000L

        /** 申请建组后等组建好（有网卡、地址、频率）的上限。 */
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
        const val GROUP_WAIT_MS = DirectGroupRules.FORMATION_WAIT_MS
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 End

        const val POLL_MS = 200L

        /** 两次申请之间的间隔。 */
        const val RETRY_GAP_MS = 300L

        /** 建好后查组还在不在的间隔。 */
        const val WATCH_MS = 3_000L

        /** 拆组时等系统回话的上限，到点照样收尾。 */
        const val REMOVE_WAIT_MS = 1_500L

        /** 拆组再设回信道时等系统回话的上限。 */
        const val UNPIN_WAIT_MS = 3_000L

        /** 安卓 6～9 指定信道时等系统回话的上限。 */
        const val PIN_WAIT_MS = 3_000L
    }
}

/**
 * 安卓 6～9 指定直连组的工作信道。系统有「设直连监听信道和工作信道」的接口但没公开（安卓 10 起有公开的按频率建组），
 * 只能按名字找；设了工作信道后，之后建的组只建在这个信道上，设成 0 是不限制。
 *
 * 接口同时要监听信道（直连设备互相发现时用），给 0 表示不动它，只改工作信道。
 */
private object LegacyP2pChannels {
    const val LISTEN_CHANNEL = 0

    private val method: Method? by lazy {
        try {
            WifiP2pManager::class.java.getMethod(
                "setWifiP2pChannels",
                WifiP2pManager.Channel::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                WifiP2pManager.ActionListener::class.java,
            )
        } catch (e: NoSuchMethodException) {
            null
        } catch (e: SecurityException) {
            null
        }
    }

    /** 发出设置，结果交给 [listener]（在建 [channel] 时给的线程上）。发不出去时返回原因，[listener] 不会被调用。 */
    fun set(manager: WifiP2pManager, channel: WifiP2pManager.Channel, operatingChannel: Int, listener: WifiP2pManager.ActionListener): String? {
        val m = method ?: return "系统里找不到设直连信道的接口"
        return try {
            m.invoke(manager, channel, LISTEN_CHANNEL, operatingChannel, listener)
            null
        } catch (e: InvocationTargetException) {
            val cause = e.targetException ?: e
            cause.javaClass.simpleName + (cause.message?.let { "：$it" } ?: "")
        } catch (e: IllegalAccessException) {
            "调用被拒绝：${e.message}"
        } catch (e: IllegalArgumentException) {
            "调用出错：${e.message}"
        }
    }
}
