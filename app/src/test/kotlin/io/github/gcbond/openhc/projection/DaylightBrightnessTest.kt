// 20261211-02        2026-12-11          移植屏幕亮度调节
// Add 2026-12-11 20261211-02 移植屏幕亮度调节 Begin
package io.github.gcbond.openhc.projection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class DaylightBrightnessTest {
    /** 验证全天各时段以及夜间模式。 */
    @Test fun daylightOnlyAndNeverInNightMode() {
        for (hour in 0..23) {
            assertEquals(hour in 7..17, DaylightBrightness.shouldBoost(hour, false))
            assertFalse(DaylightBrightness.shouldBoost(hour, true))
        }
    }
}
// Add 2026-12-11 20261211-02 移植屏幕亮度调节 End
