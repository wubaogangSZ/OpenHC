// 20261211-02        2026-12-11          移植屏幕亮度调节
// Add 2026-12-11 20261211-02 移植屏幕亮度调节 Begin
package io.github.gcbond.openhc.projection

internal object DaylightBrightness {
    /** 夜间模式关闭且本地时间在 07:00 至 18:00 时提亮。 */
    fun shouldBoost(hour: Int, night: Boolean): Boolean = !night && hour in 7 until 18
}
// Add 2026-12-11 20261211-02 移植屏幕亮度调节 End
