package io.github.gcbond.openhc.ui

import android.app.AlertDialog
import android.content.Context
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.*
import io.github.gcbond.openhc.platform.wifi.*
import java.util.BitSet

/** The handle outlives the settings dialog, but never holds an Activity. */
internal object ManualWifiShare {
    private val main = Handler(Looper.getMainLooper())
    private var handle: LocalHotspotHandle? = null
    private var message = "未开启。开启后车机可能断开当前 Wi-Fi。"
    private var update: (() -> Unit)? = null

    fun show(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("manual_wifi_share", Context.MODE_PRIVATE)
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun label(value: String) = TextView(context).apply { text = value; box.addView(this) }
        fun input(title: String, value: String, password: Boolean = false): EditText {
            label(title)
            return EditText(context).apply {
                setSingleLine(); if (password) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                setText(value); box.addView(this)
            }
        }
        fun select(title: String, values: List<String>, index: Int) : Spinner {
            label(title)
            return Spinner(context).apply {
                adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, values)
                setSelection(index.coerceIn(values.indices)); box.addView(this)
            }
        }
        val ssid = input("热点名称（SSID）", prefs.getString("ssid", "OpenHC-Car").orEmpty())
        val password = input("热点密码（8 至 63 个可打印 ASCII 字符）", prefs.getString("password", "").orEmpty(), true)
        val security = select("加密类型", listOf("WPA2-PSK（推荐）", "WPA-PSK（仅兼容测试）"), prefs.getInt("security", 0))
        val channels = listOf(0, 1, 6, 11)
        val channel = select("2.4 GHz 信道", listOf("自动", "1", "6", "11"), prefs.getInt("channel", 0))
        val toggle = Switch(context).apply { text = "开启车机热点"; box.addView(this) }
        val status = label("")
        var rendering = false
        val render = {
            rendering = true
            toggle.isChecked = handle != null
            listOf(ssid, password, security, channel).forEach { it.isEnabled = handle == null }
            status.text = message
            rendering = false
        }
        update = render
        render()
        toggle.setOnCheckedChangeListener { _, on ->
            if (rendering) return@setOnCheckedChangeListener
            if (!on) {
                handle?.stop(); handle = null; message = "已请求关闭热点"; render(); return@setOnCheckedChangeListener
            }
            val name = ssid.text.toString()
            val key = password.text.toString()
            if (name.isBlank() || name.toByteArray(Charsets.UTF_8).size > 32 || name.any { it.isISOControl() }) {
                ssid.error = "名称需为 1 至 32 字节，不能含控制字符"; render(); return@setOnCheckedChangeListener
            }
            if (key.length !in 8..63 || key.any { it.code !in 32..126 }) {
                password.error = "请填写 8 至 63 个可打印 ASCII 字符"; render(); return@setOnCheckedChangeListener
            }
            val mode = security.selectedItemPosition
            val idx = channel.selectedItemPosition
            val cfg = LegacyHotspot.configuration().apply {
                SSID = name; preSharedKey = key
                if (mode == 1) { allowedKeyManagement.clear(); allowedKeyManagement.set(WifiConfiguration.KeyMgmt.WPA_PSK) }
            }
            if (idx != 0) try {
                cfg.javaClass.getField("apChannel").setInt(cfg, channels[idx])
            } catch (_: Exception) {
                message = "此固件不支持指定信道，请改选自动"; render(); return@setOnCheckedChangeListener
            }
            prefs.edit().putString("ssid", name).putString("password", key).putInt("security", mode).putInt("channel", idx).apply()
            start(app, cfg)
            render()
        }
        AlertDialog.Builder(context).setTitle("车机 Wi-Fi 共享").setView(ScrollView(context).apply { addView(box) })
            .setPositiveButton("关闭设置", null).create().apply {
                setOnDismissListener { if (update === render) update = null }; show()
            }
    }

    private fun start(app: Context, config: WifiConfiguration) {
        lateinit var run: LocalHotspotHandle
        fun report(text: String, ended: Boolean) { main.post {
            if (handle !== run) return@post
            if (ended) { run.stop(); handle = null }
            message = text; update?.invoke()
        } }
        fun flags(bits: BitSet?, names: Array<String>): String = bits?.let {
            (0 until it.length()).filter(it::get).joinToString("/") { n -> names.getOrNull(n) ?: "#$n" }
        }.orEmpty().ifEmpty { "未报告" }
        run = LocalHotspotOwner.get(app).createManual(object : LocalHotspotEvents {
            override fun onReady(hotspot: LocalHotspot) {
                val details = optionalWifiDetails {
                    val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    val c = wifi?.let { LegacyHotspot.currentConfiguration(it) }
                    "密钥管理：${flags(c?.allowedKeyManagement, WifiConfiguration.KeyMgmt.strings)}\n单播：${flags(c?.allowedPairwiseCiphers, WifiConfiguration.PairwiseCipher.strings)}\n组播：${flags(c?.allowedGroupCiphers, WifiConfiguration.GroupCipher.strings)}"
                }
                report("热点已就绪：${hotspot.networkName}\n车机 IPv4：${hotspot.localIp}\n频率：${hotspot.frequencyMhz} MHz（${hotspot.frequencySource.label}）\n系统配置（非手机协商结果）\n$details", false)
            }
            override fun onFailed(message: String) = report("开启失败：$message", true)
            override fun onLost(message: String) = report("热点已断开：$message", true)
        }, config)
        message = "正在开启热点…"; handle = run; run.start()
    }
}

internal fun optionalWifiDetails(read: () -> String): String = try {
    read()
} catch (_: LinkageError) {
    "加密参数未报告"
} catch (_: RuntimeException) {
    "加密参数未报告"
}
