// 20261211-01        2026-12-11          移植可用分支无线连接
package io.github.gcbond.openhc.platform.wifi

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.HandlerThread
// Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
import io.github.gcbond.openhc.platform.compat.PlatformCompat
import android.os.SystemClock

/** 车主在设置里填的车机自带热点：名称、密码、频段。toString 不含名称和密码。 */
class CarHotspotSettings(val networkName: String, val passphrase: String, val band: WifiBand, val lanPhoneIp: String? = null) {
// Add 2026-12-11 20261211-01 移植可用分支无线连接 End
    override fun toString() = "CarHotspotSettings(${band.label}，网络名与密码不显示)"
}

/**
 * 用车机自带的热点（车主在车机设置里打开、在 OpenHC 里填名称和密码）给手机加入，不开本地热点。用法同 [LocalHotspotHandle]。
 *
 * 普通应用开不了、也读不到系统的热点配置，所以：
 * - 热点要车主自己先开着。[start] 后在 [FIND_WAIT_MS] 内找开着的热点网卡（[LocalHotspotRules.pickInterface]），找不到就明说；
 * - 名称、密码用车主填的；BSSID 读热点网卡的硬件地址，读不到（安卓 11 起）由它的 IPv6 链路本地地址反推
 *   （[LocalHotspotRules.pickBssid]）；手机按 BSSID 找网，地址不对不加入；
 * - 频率按车主选的频段报常用信道（[LocalHotspotRules.estimateFrequency]）：同一频段内信道报错了手机还能自己找到（2026-11 实车）。
 * - 热点是车主的，[stop] 不关它；开着期间每 [WATCH_MS] 看一次网卡上的地址还在不在，没了报 [LocalHotspotEvents.onLost]。
 *
 * 车机自带热点能开在 5 GHz（本地热点在不少车机上只能 2.4 GHz），开着时系统不扫描 WiFi，投屏不容易被打断。
 * 线程：自己的工作线程；[LocalHotspotEvents] 在这条线程上回调。
 */
class CarHotspot(
    context: Context,
    private val settings: CarHotspotSettings,
    private val events: LocalHotspotEvents,
    private val log: (String) -> Unit,
) : LocalHotspotHandle {
    private val app: Context = context.applicationContext ?: context
    private val thread = HandlerThread("OpenHC-CarHotspot").also { it.start() }
    private val handler = Handler(thread.looper)

    // 以下只在工作线程上访问。
    private var stopped = false
    private var deadline = 0L
    private var ready: LocalHotspot? = null
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
    private var lostSamples = 0
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
    private val find = Runnable { find() }
    private val watch = Runnable { watch() }

    override fun start() {
        handler.post {
            deadline = now() + FIND_WAIT_MS
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
            log(if (settings.lanPhoneIp != null) "认证通过，复核共享 Wi-Fi 配置" else "用车机自带热点（$settings）：找开着的热点网卡")
            // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
            find()
        }
    }

    /** 停止并退出工作线程。没找到热点、热点丢了时自己已经置了 [stopped]，这里照样要退线程。 */
    override fun stop() {
        handler.post {
            stopped = true
            handler.removeCallbacksAndMessages(null)
            PlatformCompat.quitThread(thread)
        }
    }

    private fun find() {
        if (stopped || ready != null) return
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
        if (settings.lanPhoneIp != null) {
            val network = try { readLan() } catch (e: RuntimeException) {
                events.onFailed("局域网：${e.message ?: e.javaClass.simpleName}")
                return
            }
            ready = network
            log("局域网就绪：车机 ${network.localIp}，手机 ${network.existingPhoneIp}，${network.frequencyMhz} MHz（${network.frequencySource.label}）")
            events.onReady(network)
            handler.postDelayed(watch, WATCH_MS)
            return
        }
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
        val picked = LocalHotspotRules.pickInterface(emptyMap(), InterfaceAddresses.ipv4Snapshot(), stationIpv4())
        if (picked == null) {
            if (now() < deadline) {
                handler.postDelayed(find, POLL_MS)
                return
            }
            stopped = true
            events.onFailed("没找到车机自带热点：请先在车机设置里打开热点，再连接（等了 ${FIND_WAIT_MS / 1000} 秒）")
            return
        }
        val (iface, ip) = picked
        val hardware = InterfaceAddresses.hardwareAddress(iface)
        val linkLocal = InterfaceAddresses.linkLocalMac(iface)
        val (bssid, macSource) = LocalHotspotRules.pickBssid(null, hardware, null, linkLocal)
        log(
            "热点网卡 $iface（$ip）：硬件地址 ${MacText.mask(MacText.of(hardware) ?: "读不到")}，" +
                "由 IPv6 链路本地地址反推 ${MacText.mask(linkLocal ?: "推不出")}；BSSID 用 ${macSource.label}",
        )
        InterfaceAddresses.crossCheck(MacText.of(hardware), linkLocal)?.let(log)
        if (macSource == HotspotMacSource.PLACEHOLDER) log("读不到热点的真实地址，连接串里用占位值：手机认不出这个热点，多半连不上")
        val (frequency, frequencySource) = LocalHotspotRules.estimateFrequency(HotspotBandHint(settings.band, 0))
        val hotspot = LocalHotspot(
            ip, settings.networkName, bssid, settings.passphrase, frequency, iface, macSource, frequencySource, HotspotSecurity.OK,
        )
        ready = hotspot
        log("车机自带热点就绪：$hotspot；频率：${frequencySource.label}")
        events.onReady(hotspot)
        handler.postDelayed(watch, WATCH_MS)
    }

    private fun watch() {
        val current = ready ?: return
        if (stopped) return
        val addresses = InterfaceAddresses.ipv4Snapshot()[current.interfaceName].orEmpty()
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
        val lost = if (settings.lanPhoneIp != null) {
            // Roaming to another AP or briefly losing SSID/BSSID visibility does not break a TCP session.
            lostSamples = if (current.localIp !in addresses || stationIpv4() != current.localIp) lostSamples + 1 else 0
            lostSamples >= 3
        } else current.localIp !in addresses
        if (lost) {
            stopped = true
            events.onLost("${if (settings.lanPhoneIp != null) "局域网连接已变化" else "车机自带热点关了"}（${current.interfaceName} 上的 ${current.localIp} 已不可用）")
            return
        }
        handler.postDelayed(watch, WATCH_MS)
    }

    @Suppress("DEPRECATION")
    /** 复用可用版共享局域网参数，回读车机实际地址和频率。 */
    private fun readLan(): LocalHotspot {
        val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val info = wifi?.connectionInfo ?: error("请先连接第三方 Wi-Fi")
        val ip = stationIpv4() ?: error("Wi-Fi 未获得 IPv4")
        val iface = stationInterface(ip, InterfaceAddresses.ipv4Snapshot())
        val name = LocalHotspotRules.networkName(info.ssid) ?: error("无法读取当前 SSID，请检查 Wi-Fi 权限和定位设置")
        requireLanConfig(name, ip, settings)
        val bssid = info.bssid ?: error("无法读取路由器 BSSID")
        require(bssid != "02:00:00:00:00:00" && bssid != "00:00:00:00:00:00") { "系统隐藏了路由器 BSSID" }
        val mhz = if (android.os.Build.VERSION.SDK_INT >= 21) info.frequency else runCatching { wifi.scanResults.firstOrNull { it.BSSID.equals(bssid,true) }?.frequency }.getOrNull() ?: 0
        val (freq, source) = LocalHotspotRules.estimateFrequency(HotspotBandHint(settings.band,0), mhz)
        return LocalHotspot(ip,name,bssid,settings.passphrase,freq,iface,HotspotMacSource.REPORTED,source,HotspotSecurity.OK,settings.lanPhoneIp)
        // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
    }

    /** 车机作为终端连着别的 WiFi 时的 IPv4：选热点网卡时排除它。 */
    @Suppress("DEPRECATION")
    private fun stationIpv4(): String? = try {
        val ip = (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.connectionInfo?.ipAddress ?: 0
        if (ip == 0) null else "${ip and 0xFF}.${ip ushr 8 and 0xFF}.${ip ushr 16 and 0xFF}.${ip ushr 24 and 0xFF}"
    } catch (e: RuntimeException) {
        null
    }

    private fun now() = SystemClock.elapsedRealtime()

    // Add 2026-12-11 20261211-01 移植可用分支无线连接 Begin
    companion object {
        /** 从系统地址表找到当前 WiFi 的网卡。 */
        internal fun stationInterface(ip: String, snapshot: Map<String, Set<String>>): String {
            val matching = snapshot.filterValues { ip in it }.keys
            check(matching.isNotEmpty()) { "车机 Wi-Fi 地址未出现在可用网卡上" }
            check(matching.size == 1) { "多个网卡使用车机 Wi-Fi 地址，无法唯一选择投屏接口" }
            return matching.single()
        }
        /** 读取当前连接的 WiFi 名称，供设置页回填。 */
        fun currentSsid(context: Context): String? = runCatching {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            LocalHotspotRules.networkName(wifi.connectionInfo.ssid)
        }.getOrNull()

        /** 开始认证前校对车主填写的共享局域网信息。 */
        fun precheck(context: Context, settings: CarHotspotSettings) {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val info = wifi.connectionInfo ?: error("请先连接第三方 Wi-Fi")
            val raw = info.ipAddress
            require(raw != 0) { "车机 Wi-Fi 未获得 IPv4" }
            requireLanConfig(LocalHotspotRules.networkName(info.ssid), (0..3).joinToString(".") { ((raw ushr (8 * it)) and 255).toString() }, settings)
        }

        /** 共享局域网是配置边界，确认网络和手机地址对应。 */
        internal fun requireLanConfig(name: String?, ip: String, settings: CarHotspotSettings) {
            require(name != null) { "无法读取当前 Wi-Fi 名称" }
            require(name == settings.networkName) { "当前 Wi-Fi「$name」，已保存「${settings.networkName}」。请到连接方式更新局域网配置" }
            require(ip != settings.lanPhoneIp) { "请填写手机 IP，而不是车机 IP" }
            require(io.github.gcbond.openhc.core.common.codec.Ipv4Text.isCanonical(settings.lanPhoneIp.orEmpty())) { "请填写手机 Wi-Fi 详情中的 IPv4" }
        }
    // Add 2026-12-11 20261211-01 移植可用分支无线连接 End
        /** 车主刚打开热点时网卡可能还没地址，最多等这么久。 */
        const val FIND_WAIT_MS = 5_000L
        const val POLL_MS = 500L
        const val WATCH_MS = 2_000L
    }
}
