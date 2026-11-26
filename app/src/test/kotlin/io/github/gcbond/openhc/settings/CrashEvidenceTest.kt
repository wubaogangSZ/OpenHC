package io.github.gcbond.openhc.settings

import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class CrashEvidenceTest {
    @Test fun preservesFramesAndCausesWithoutExceptionMessages() {
        val report = CrashEvidence.report(Thread.currentThread(), IllegalStateException("private-value", NoSuchMethodError("private-method")))
        assertTrue("IllegalStateException" in report && "NoSuchMethodError" in report && "CrashEvidenceTest" in report)
        assertFalse("private-" in report)
    }
}
