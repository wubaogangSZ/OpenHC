package io.github.gcbond.openhc.wireless

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectedPhoneGateTest {
    @Test fun onlyLastPhoneWithPositiveEvidenceCanDial() {
        val gate = ConnectedPhoneGate()
        assertFalse(gate.allows(null, "AA", true))
        assertFalse(gate.allows("AA", "BB", true))
        assertFalse(gate.allows("AA", "AA", null))
        assertTrue(gate.allows("AA", "aa", true))
        gate.observe("aa", true)
        assertTrue(gate.allows("AA", "AA", null))
        assertFalse(gate.allows("AA", "AA", false))
        assertFalse(gate.allows("AA", "AA", null))
        gate.observe("aa", true)
        gate.observe("aa", false)
        assertFalse(gate.allows("AA", "AA", null))
        gate.observe("aa", true)
        gate.reset()
        assertFalse(gate.allows("AA", "AA", null))
    }
}
