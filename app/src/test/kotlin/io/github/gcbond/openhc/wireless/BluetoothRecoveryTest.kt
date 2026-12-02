package io.github.gcbond.openhc.wireless

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BluetoothRecoveryTest {
    @Test fun firstFailureCanRecoverButRepeatedFailuresCannotFlapRadio() {
        assertTrue(BluetoothRecovery.cooldownOver(null, 1000))
        assertFalse(BluetoothRecovery.cooldownOver(1000, 120999))
        assertTrue(BluetoothRecovery.cooldownOver(1000, 121000))
    }
}
