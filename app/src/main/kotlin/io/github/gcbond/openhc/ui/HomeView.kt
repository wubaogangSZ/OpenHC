//WBG            20261202-02        2026-12-02          车机宽屏首页双栏等高
//WBG            20261202-01        2026-12-02          首页并列展示有线和无线连接
package io.github.gcbond.openhc.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import io.github.gcbond.openhc.BuildConfig
import io.github.gcbond.openhc.IdentityLoader
import io.github.gcbond.openhc.R
import io.github.gcbond.openhc.connection.ConnectionUiState
import io.github.gcbond.openhc.connection.Notice
import io.github.gcbond.openhc.connection.Phase
import io.github.gcbond.openhc.connection.Step
import io.github.gcbond.openhc.settings.WirelessPreferences
import io.github.gcbond.openhc.wireless.WirelessPhase
import io.github.gcbond.openhc.wireless.WirelessUiState

/** 首页上和有线连接有关的操作。 */
internal class HomeActions(
    val onStart: () -> Unit,
    val onStop: () -> Unit,
    val onRetryNow: () -> Unit,
    val onGrantVpn: () -> Unit,
    val onResetTrustStore: () -> Unit,
)

/** 首页左栏「无线连接」上的操作。 */
internal class WirelessActions(
    val onStart: () -> Unit,
    val onQuickReconnect: (String) -> Unit,
    val onRecoverBluetooth: () -> Unit,
    val onRecoverDirect: () -> Unit,
    val onStop: () -> Unit,
    val onShowProjection: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onOpenAppSettings: () -> Unit,
    val onEnableBluetooth: () -> Unit,
    val onResetTrustStore: () -> Unit,
)

/** 二维码外面补的白边占边长的比例（约 2 个模块）。 */
private const val QR_EXTRA_QUIET = 0.04f

/**
 * 首页：左上应用名、右上「设置」；左栏无线（二维码、连接码），右栏有线（状态、提示、配对时的连接码）。
 *
 * android4-support 分支：改成普通 View 树。宽屏（[Dimens.WIDE_PAGE_MIN] 以上）排两栏，窄屏排一列整页滚动。
 * 每次状态变化都由 [HomeView.render] 重画整页 —— 状态是小对象、页面也不复杂，重建比做增量更新省事且不易出错。
 */
internal class HomeView(context: Context) : ScrollView(context) {

    // Add By WBG 2026-12-02 20261202-02 车机宽屏首页双栏等高 Begin
    /** 1024 像素宽的横屏车机使用双栏，其余屏幕沿用原有宽度断点。 */
    private val wide: Boolean
        get() {
            val screen = resources.displayMetrics
            return screen.widthPixels >= context.dp(Dimens.WIDE_PAGE_MIN) ||
                (screen.widthPixels == 1024 && screen.widthPixels > screen.heightPixels)
        }
    // Add By WBG 2026-12-02 20261202-02 车机宽屏首页双栏等高 End

    private val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    init {
        setBackgroundColor(Palette.Background)
        isFillViewport = true
        addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 Begin
    /** 宽屏并排展示两种连接，窄屏将有线入口放在二维码上方。 */
    // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 End
    fun render(
        // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 Begin
        wired: ConnectionUiState,
        actions: HomeActions,
        onShowWiredProjection: () -> Unit,
        // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 End
        wireless: WirelessUiState,
        identity: IdentityLoader.Result,
        wirelessActions: WirelessActions,
        onOpenSettings: () -> Unit,
        onExit: () -> Unit,
    ) {
        val prefs = WirelessPreferences(context)
        val identityLoaded = identity is IdentityLoader.Result.Loaded
        // 设置是在设置页里改的，回到首页时重新读，拿到的都是新值。
        val wirelessOff = prefs.wiredOnly && !wireless.active
        val compact = resources.displayMetrics.heightPixels < context.dp(Dimens.CompactHeight)
        val side = context.dp(if (wide) Dimens.PageSide else Dimens.PageSideNarrow)

        root.removeAllViews()
        root.setPadding(side, 0, side, 0)

        root.addView(topBar(onOpenSettings, onExit))
        identityNotice(identity)?.let { root.addView(it) }

        val wirelessCard = wirelessCard(wireless, identityLoaded, wirelessOff, wirelessActions, compact)
        val qr = wireless.qrCode.takeIf { wireless.phase == WirelessPhase.WAITING_FOR_SCAN }
        // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 Begin
        val gap = context.dp(12f)
        val pageWidth = resources.displayMetrics.widthPixels - side * 2
        val wirelessWidth = if (wide) (pageWidth - gap) * 3 / 5 else pageWidth
        val wiredWidth = if (wide) pageWidth - gap - wirelessWidth else pageWidth
        val available = wirelessWidth - context.dp(32f)
        // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 End
        val qrSize = if (wide) minOf(context.dp(336f), (available - context.dp(24f)) * 2 / 5,
            (resources.displayMetrics.heightPixels - context.dp(164f)).coerceAtLeast(context.dp(110f)))
        else minOf(available, context.dp(QrPinLayout.MAX_QR))
        val panel = LinearLayout(context).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            if (wide) minimumHeight = qrSize
            addView(wirelessCard, if (wide) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-1, -2))
        }
        if (qr != null) {
            val qrPanel = context.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(ImageView(context).apply {
                    contentDescription = "无线连接二维码"
                    setBackgroundColor(android.graphics.Color.WHITE)
                    setImageBitmap(QrCodes.bitmap(qr, qrSize))
                    (drawable as? android.graphics.drawable.BitmapDrawable)?.paint?.isFilterBitmap = false
                }, LinearLayout.LayoutParams(qrSize, qrSize))
            }
            panel.addView(qrPanel, LinearLayout.LayoutParams(if (wide) -2 else -1, -2).apply {
                if (wide) leftMargin = context.dp(24f) else topMargin = context.dp(12f)
            })
        }
        // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 Begin
        val wirelessPanel = cardBox(context, panel)
        val wiredPanel = wiredCard(wired, identityLoaded, actions, onShowWiredProjection, compact,
            (wiredWidth - context.dp(32f)) / resources.displayMetrics.density)
        val cards = LinearLayout(context).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            // Add By WBG 2026-12-02 20261202-02 车机宽屏首页双栏等高 Begin
            // 横排以较高卡片撑开整行，再由 LinearLayout 把两张卡片量到同高。
            val cardHeight = if (wide) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
            addView(if (wide) wirelessPanel else wiredPanel, LinearLayout.LayoutParams(wirelessWidth, cardHeight))
            addView(if (wide) wiredPanel else wirelessPanel, LinearLayout.LayoutParams(wiredWidth, cardHeight).apply {
                if (wide) leftMargin = gap else topMargin = gap
            })
            // Add By WBG 2026-12-02 20261202-02 车机宽屏首页双栏等高 End
        }
        root.addView(cards, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(8f) })
        // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 End

        root.addView(footer(prefs, compact), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(12f)
            bottomMargin = context.dp(16f)
        })
    }

    /** 顶栏：左边应用名，右上「设置」。 */
    private fun topBar(onOpenSettings: () -> Unit, onExit: () -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(pageTitle(context, context.getString(R.string.app_name)), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(topBarButton(context, context.getString(R.string.action_settings), onOpenSettings))
        row.addView(topBarButton(context, context.getString(R.string.action_exit_app), onExit))
        return row
    }

    /** 缺连接参数时的提示卡片：醒目的提醒色底，正常时不显示。 */
    private fun identityNotice(identity: IdentityLoader.Result): View? {
        val text = when (identity) {
            IdentityLoader.Result.Missing -> context.getString(R.string.home_identity_missing)
            is IdentityLoader.Result.Invalid -> context.getString(R.string.home_identity_invalid, identity.reason)
            is IdentityLoader.Result.Loaded -> return null
        }
        val inner = context.column()
        inner.addView(context.textView(context.getString(R.string.home_identity_title), sizeSp = 16f, color = Palette.Warn, bold = true))
        inner.addView(
            context.textView(text, sizeSp = 13f, color = Palette.Text).apply {
                setPadding(0, context.dp(4f), 0, 0)
            },
        )
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.roundedBackground(0x29FFB74D, 10f)
            setPadding(context.dp(12f), context.dp(10f), context.dp(12f), context.dp(10f))
            addView(inner)
        }.also {
            it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(8f)
            }
        }
    }

    /** 左栏「无线连接」。 */
    private fun wirelessCard(
        state: WirelessUiState,
        identityLoaded: Boolean,
        wirelessOff: Boolean,
        actions: WirelessActions,
        compact: Boolean,
    ): View {
        val problem = !wirelessOff && state.notice != null
        val status = if (wirelessOff) context.getString(R.string.home_wireless_off_title) else wirelessPhaseTitle(context, state)

        val inner = context.column()
        inner.addView(
            context.textView(
                context.getString(R.string.home_wireless_header, status),
                sizeSp = if (compact) 12f else 14f,
                color = if (problem) Palette.Warn else Palette.Muted,
            ),
        )
        inner.addView(View(context), LinearLayout.LayoutParams(1, context.dp(6f)))

        statusContent(inner, state, identityLoaded, wirelessOff, actions, compact)
        return inner
    }

    /** 等扫码：说明、二维码、连接码、地址提示、底部状态和「停止」。 */
    private fun scanContent(
        inner: LinearLayout,
        state: WirelessUiState,
        qr: String,
        actions: WirelessActions,
        compact: Boolean,
    ) {
        inner.addView(rowDescription(context, wirelessHint(context, state)))

        val qrHolder = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, context.dp(8f), 0, context.dp(8f))
        }
        // 二维码按卡片宽度算，最大 260dp。
        val screenWidth = resources.displayMetrics.widthPixels
        // Add By WBG 2026-12-02 20261202-02 车机宽屏首页双栏等高 Begin
        val side = context.dp(if (wide) Dimens.PageSide else Dimens.PageSideNarrow)
        // Add By WBG 2026-12-02 20261202-02 车机宽屏首页双栏等高 End
        // Add By WBG 2026-12-02 20261202-02 车机宽屏首页双栏等高 Begin
        val available = if (wide) {
        // Add By WBG 2026-12-02 20261202-02 车机宽屏首页双栏等高 End
            ((screenWidth - side * 2 - context.dp(24f)) * 0.615f).toInt()
        } else {
            screenWidth - side * 2 - context.dp(32f)
        }
        val qrPx = minOf(available, context.dp(QrPinLayout.MAX_QR)).coerceAtLeast(context.dp(QrPinLayout.FLOOR_QR))
        val bitmap = QrCodes.bitmap(qr, qrPx)
        qrHolder.addView(ImageView(context).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(android.graphics.Color.WHITE)
            // 老车机屏幕小，不做平滑，模块边缘保持锐利。
            (drawable as? android.graphics.drawable.BitmapDrawable)?.paint?.isFilterBitmap = false
        }, LinearLayout.LayoutParams(qrPx, qrPx).apply {
            setPadding(0, 0, 0, 0)
        })

        state.pinCode?.let { pin ->
            val (box, gap) = QrPinLayout.pinRow(
                qrPx / resources.displayMetrics.density,
                pin.length,
                if (compact) QrPinLayout.PIN_BOX_COMPACT else QrPinLayout.PIN_BOX,
            )
            if (box > 0f) {
                qrHolder.addView(View(context), LinearLayout.LayoutParams(1, context.dp(12f)))
                qrHolder.addView(pinBoxes(context, pin, box, gap))
            }
        }
        inner.addView(qrHolder)

        if (state.addressMismatch) {
            inner.addView(rowDescription(context, context.getString(R.string.wireless_warning_manual_address), warn = true))
        }
        state.bluetoothAddress?.let { address ->
            inner.addView(
                rowDescription(
                    context,
                    context.getString(
                        if (state.bluetoothSource == io.github.gcbond.openhc.connection.BluetoothSource.MANUAL) {
                            R.string.wireless_address_used_manual
                        } else {
                            R.string.wireless_address_used_system
                        },
                        address,
                    ),
                ),
            )
            inner.addView(rowDescription(context, context.getString(R.string.wireless_address_check_hint)))
        }
        state.notice?.let {
            inner.addView(rowDescription(context, wirelessNoticeText(context, it), warn = true))
        }

        // 底部一行：左边无线方式和广播情况，右边「停止」。
        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val info = listOfNotNull(
            context.getString(R.string.wireless_network_line),
            state.beacon?.let { wirelessBeaconText(context, it) },
        ).joinToString("\n")
        bottom.addView(context.textView(info, sizeSp = 12f, color = Palette.Muted), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(
            pillButton(context, context.getString(R.string.action_stop), primary = false, enabled = state.phase != WirelessPhase.STOPPING, onClick = actions.onStop),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = context.dp(12f)
            },
        )
        inner.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(8f)
        })
    }

    /** 没有二维码时：居中说明、连接码、提示和按钮。 */
    private fun statusContent(
        inner: LinearLayout,
        state: WirelessUiState,
        identityLoaded: Boolean,
        wirelessOff: Boolean,
        actions: WirelessActions,
        compact: Boolean,
    ) {
        val prefs = WirelessPreferences(context)
        val message = if (state.recoveringWifi) {
            "正在恢复车机 Wi-Fi，蓝牙保持开启"
        } else if (prefs.directGroup && state.step == io.github.gcbond.openhc.wireless.WirelessStep.NEGOTIATING_WIFI) {
            "蓝牙已认证，正在准备 Wi-Fi 直连"
        } else if (wirelessOff) {
            context.getString(R.string.home_wireless_off_note)
        } else if (state.recoveringRadio) {
            context.getString(R.string.bluetooth_recovering)
        } else if (state.pendingRetry != null) {
            context.getString(R.string.wireless_retry_pending, io.github.gcbond.openhc.wireless.FailureRetry.DELAY_MS / 1000, state.pendingRetry, io.github.gcbond.openhc.wireless.FailureRetry.LIMIT)
        } else {
            wirelessHint(context, state)
        }
        inner.addView(
            context.textView(message, sizeSp = if (compact) 17f else 20f).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, context.dp(16f), 0, 0)
            },
        )
        if (state.phase == WirelessPhase.IDLE && !wirelessOff) {
            inner.addView(
                rowDescription(context, context.getString(R.string.wireless_tagline)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                },
            )
        }
        if (!wirelessOff) {
            val mode = when { prefs.directGroup -> "Wi-Fi 直连"; prefs.sharedLan -> "第三方局域网"; else -> "车机热点" }
            inner.addView(rowDescription(context, "当前方式：$mode").apply {
                gravity = Gravity.CENTER_HORIZONTAL
            })
            if (prefs.directGroup && state.lastDirectFailure && !state.recoveringWifi && !state.recoveringRadio &&
                state.phase in listOf(WirelessPhase.IDLE, WirelessPhase.WAITING_FOR_SCAN)) {
                inner.addView(rowDescription(context, "上次：蓝牙已认证，Wi-Fi 直连建组失败", warn = true).apply { gravity = Gravity.CENTER })
                if (android.os.Build.VERSION.SDK_INT < 29) inner.addView(actionButton(context, "恢复 Wi-Fi 直连", actions.onRecoverDirect),
                    LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
            }
        }
        state.pinCode?.let { pin ->
            inner.addView(rowDescription(context, "连接码").apply {
                gravity = Gravity.CENTER
                setPadding(0, context.dp(16f), 0, 0)
            })
            inner.addView(context.textView(pin, sizeSp = if (compact) 26f else 32f, bold = true).apply {
                gravity = Gravity.CENTER
                typeface = android.graphics.Typeface.MONOSPACE
            })
        }
        if (state.addressMismatch && state.phase != WirelessPhase.IDLE) {
            inner.addView(rowDescription(context, context.getString(R.string.wireless_warning_manual_address), warn = true))
        }
        state.notice?.takeUnless { wirelessOff && it == io.github.gcbond.openhc.wireless.WirelessNotice.WiredOnly }?.let {
            inner.addView(rowDescription(context, wirelessNoticeText(context, it), warn = true))
        }
        if (state.phase == WirelessPhase.IDLE && !wirelessOff) {
            state.autoHold?.let { hold ->
                wirelessAutoHoldText(context, hold)?.let { inner.addView(rowDescription(context, it)) }
            }
        }
        state.beacon?.let { wirelessBeaconText(context, it) }?.let { inner.addView(rowDescription(context, it)) }

        inner.addView(
            wirelessButtons(state, identityLoaded, wirelessOff, actions),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(16f)
                bottomMargin = context.dp(8f)
            },
        )
    }

    // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 Begin
    /** 按当前状态展示可用的无线操作，同一行均分宽度。 */
    // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 End
    private fun wirelessButtons(
        state: WirelessUiState,
        identityLoaded: Boolean,
        wirelessOff: Boolean,
        actions: WirelessActions,
    ): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 Begin
        /** 按钮可随文字增高，兼容窄屏和大字体。 */
        fun add(text: String, primary: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
            row.addView(
                pillButton(context, text, primary = primary, enabled = enabled, onClick = onClick).apply {
                    minimumHeight = context.dp(48f)
                    setPadding(context.dp(4f), context.dp(4f), context.dp(4f), context.dp(4f))
                },
                LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (row.childCount > 0) leftMargin = context.dp(6f)
                },
            )
        }
        // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 End
        if (!wirelessOff && !state.recoveringRadio && !state.recoveringWifi && state.pendingRetry == null && android.os.Build.VERSION.SDK_INT < 33 &&
            (state.phase == WirelessPhase.IDLE || (state.phase == WirelessPhase.WAITING_FOR_SCAN && state.qrCode != null))) {
            add(context.getString(R.string.bluetooth_recover_short), primary = false, onClick = actions.onRecoverBluetooth)
        }
        if (state.phase != WirelessPhase.IDLE || state.pendingRetry != null || state.recoveringRadio || state.recoveringWifi) {
            if (state.phase == WirelessPhase.PROJECTING) {
                add(context.getString(R.string.action_show_projection), primary = true, onClick = actions.onShowProjection)
            }
            add(
                context.getString(R.string.action_stop),
                primary = false,
                enabled = state.phase != WirelessPhase.STOPPING,
                onClick = actions.onStop,
            )
            return row
        }
        if (wirelessOff) {
            add(context.getString(R.string.wireless_action_open_settings), primary = true, onClick = actions.onOpenSettings)
            return row
        }
        val start = context.getString(R.string.wireless_action_start)
        when (val notice = state.notice) {
            is io.github.gcbond.openhc.wireless.WirelessNotice.PermissionsDenied -> if (notice.permanently) {
                add(context.getString(R.string.wireless_action_app_settings), primary = true, onClick = actions.onOpenAppSettings)
                add(start, primary = false, onClick = actions.onStart)
            } else {
                add(context.getString(R.string.wireless_action_grant), primary = true, onClick = actions.onStart)
            }
            io.github.gcbond.openhc.wireless.WirelessNotice.BluetoothOff -> {
                add(context.getString(R.string.wireless_action_enable_bt), primary = true, onClick = actions.onEnableBluetooth)
                add(start, primary = false, onClick = actions.onStart)
            }
            io.github.gcbond.openhc.wireless.WirelessNotice.BluetoothAddressMissing ->
                add(context.getString(R.string.wireless_action_fill_bt), primary = true, onClick = actions.onOpenSettings)
            io.github.gcbond.openhc.wireless.WirelessNotice.WiredOnly ->
                add(context.getString(R.string.wireless_action_open_settings), primary = true, onClick = actions.onOpenSettings)
            is io.github.gcbond.openhc.wireless.WirelessNotice.TrustStoreCorrupt ->
                add(context.getString(R.string.action_reset_trust), primary = true, onClick = actions.onResetTrustStore)
            else -> {
                val last = WirelessPreferences(context).lastPhone
                add(start, primary = last == null, enabled = identityLoaded, onClick = actions.onStart)
                if (last != null) {
                    add(context.getString(R.string.wireless_quick_reconnect), primary = true, enabled = identityLoaded) {
                        actions.onQuickReconnect(last)
                    }
                }
            }
        }
        return row
    }

    /** 右栏「有线连接」。 */
    private fun wiredCard(
        state: ConnectionUiState,
        identityLoaded: Boolean,
        actions: HomeActions,
        onShowProjection: () -> Unit,
        compact: Boolean,
        // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 Begin
        widthDp: Float,
        // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 End
    ): View {
        // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 Begin
        // 窄屏把空闲入口压成一行，扫码时也能直接点有线。
        // Add By WBG 2026-12-02 20261202-02 车机宽屏首页双栏等高 Begin
        if (!wide && state.phase == Phase.IDLE && state.notice == null) {
        // Add By WBG 2026-12-02 20261202-02 车机宽屏首页双栏等高 End
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(cardHeading(context, context.getString(R.string.home_wired_title)), LinearLayout.LayoutParams(0, -2, 1f))
                addView(pillButton(context, context.getString(R.string.action_start), enabled = identityLoaded, onClick = actions.onStart))
            }
            return cardBox(context, row)
        }
        // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 End
        val warning = state.phase == Phase.USB_DEBUGGING_ON || state.phase == Phase.REPLUG_REQUIRED ||
            state.step == Step.PHONE_SWITCH_SLOW
        val inner = context.column()
        inner.addView(cardHeading(context, context.getString(R.string.home_wired_title)))
        inner.addView(
            context.textView(
                phaseTitle(context, state.phase),
                sizeSp = 18f,
                color = if (warning) Palette.Warn else Palette.Text,
                bold = true,
            ).apply { setPadding(0, context.dp(6f), 0, 0) },
        )
        inner.addView(
            context.textView(phaseHint(context, state), sizeSp = 13f, color = if (warning) Palette.Warn else Palette.Muted).apply {
                setPadding(0, context.dp(6f), 0, 0)
            },
        )
        val pin = state.pinCode
        if (state.phase == Phase.PAIRING && pin != null) {
            val (box, gap) = QrPinLayout.pinRow(
                widthDp,
                pin.length,
                if (compact) QrPinLayout.PIN_BOX_COMPACT else QrPinLayout.PIN_BOX,
            )
            if (box > 0f) {
                inner.addView(pinBoxes(context, pin, box, gap), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = context.dp(12f)
                })
            }
        }
        state.notice?.let {
            inner.addView(
                rowDescription(context, noticeText(context, it), warn = true).apply {
                    setPadding(0, context.dp(6f), 0, 0)
                },
            )
        }

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun add(text: String, primary: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
            buttons.addView(
                pillButton(context, text, primary = primary, enabled = enabled, onClick = onClick),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (buttons.childCount > 0) leftMargin = context.dp(12f)
                },
            )
        }
        if (state.phase == Phase.IDLE) {
            when (state.notice) {
                Notice.VpnConsentRequired -> add(context.getString(R.string.action_grant_vpn), true, onClick = actions.onGrantVpn)
                is Notice.TrustStoreCorrupt -> add(context.getString(R.string.action_reset_trust), true, onClick = actions.onResetTrustStore)
                else -> add(context.getString(R.string.action_start), true, enabled = identityLoaded, onClick = actions.onStart)
            }
        } else {
            if (state.phase == Phase.PROJECTING) {
                add(context.getString(R.string.action_show_projection), true, onClick = onShowProjection)
            }
            if (state.phase == Phase.REPLUG_REQUIRED) {
                add(context.getString(R.string.action_retry_now), false, onClick = actions.onRetryNow)
            }
            add(context.getString(R.string.action_stop), false, enabled = state.phase != Phase.STOPPING, onClick = actions.onStop)
        }
        inner.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(14f)
        })
        return cardBox(context, inner)
    }

    /** 左下角：版本、当前模式。 */
    private fun footer(prefs: WirelessPreferences, compact: Boolean): View {
        val mode = if (prefs.wiredOnly) {
            context.getString(R.string.home_mode_wired_only)
        } else {
            // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 Begin
            val parts = mutableListOf(context.getString(R.string.home_mode_both))
            // Add By WBG 2026-12-02 20261202-01 首页并列展示有线和无线连接 End
            if (prefs.connectOnBluetooth) parts += context.getString(R.string.home_mode_connect_on_bt)
            parts.joinToString(" · ")
        }
        val text = context.getString(R.string.home_version, BuildConfig.VERSION_NAME) + "\n" +
            context.getString(R.string.home_mode, mode)
        return context.textView(text, sizeSp = if (compact) 11f else 12f, color = Palette.Muted)
    }
}
