// 20261211-04        2026-12-11          新增重置蓝牙按钮
// Add 2026-12-11 20261211-04 新增重置蓝牙按钮 Begin
package io.github.gcbond.openhc.wireless

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BluetoothRecoveryTest {
    /** 冷却期间不能连续重启车机蓝牙。 */
    @Test fun firstFailureCanRecoverButRepeatedFailuresCannotFlapRadio() {
        assertTrue(BluetoothRecovery.cooldownOver(null, 1000))
        assertFalse(BluetoothRecovery.cooldownOver(1000, 120999))
        assertTrue(BluetoothRecovery.cooldownOver(1000, 121000))
    }
}
// Add 2026-12-11 20261211-04 新增重置蓝牙按钮 End
