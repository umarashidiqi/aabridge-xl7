package dev.caraalink.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

/** The log names why the last process ended, so a kill from outside reads as one. */
class ExitReasonsTest {

    @Test
    fun knownReasonsAreNamed() {
        // ApplicationExitInfo.REASON_SIGNALED, REASON_LOW_MEMORY, REASON_USER_REQUESTED.
        assertEquals("SIGNALED", ExitReasons.reasonName(2))
        assertEquals("LOW_MEMORY", ExitReasons.reasonName(3))
        assertEquals("USER_REQUESTED", ExitReasons.reasonName(10))
        // Seen on a phone after an install: Android 14's REASON_PACKAGE_UPDATED.
        assertEquals("PACKAGE_UPDATED", ExitReasons.reasonName(16))
    }

    @Test
    fun aReasonFromANewerAndroidKeepsItsNumber() {
        assertEquals("UNKNOWN(99)", ExitReasons.reasonName(99))
    }
}
