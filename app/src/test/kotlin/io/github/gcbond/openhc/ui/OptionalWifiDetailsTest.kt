package io.github.gcbond.openhc.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class OptionalWifiDetailsTest {
    @Test fun optionalRomFieldsDoNotBreakReadiness() {
        assertEquals("CCMP", optionalWifiDetails { "CCMP" })
        assertEquals("加密参数未报告", optionalWifiDetails { throw NoSuchFieldError() })
        assertEquals("加密参数未报告", optionalWifiDetails { throw SecurityException() })
    }
}
