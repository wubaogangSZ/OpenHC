package io.github.gcbond.openhc.projection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class DaylightBrightnessTest {
    @Test fun daylightOnlyAndNeverInNightMode() {
        for (hour in 0..23) {
            assertEquals(hour in 7..17, DaylightBrightness.shouldBoost(hour, false))
            assertFalse(DaylightBrightness.shouldBoost(hour, true))
        }
    }
}
