package dev.caraalink.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionSummaryTest {
    @Test
    fun averagesFramesOverTheSession() {
        val s = SessionSummary.of(endedAt = 5L, durationMs = 60_000, aaFrames = 1_800, reconnects = 1, misses = 2, dropped = 3)
        assertEquals(30, s.aaFps)
    }

    @Test
    fun survivesARoundTrip() {
        val s = SessionSummary(1_700_000_000_000, 2_520_000, 28, 0, 4, 7)
        assertEquals(s, SessionSummary.decode(s.encode()))
    }

    @Test
    fun ignoresMissingOrDamagedValues() {
        assertNull(SessionSummary.decode(null))
        assertNull(SessionSummary.decode("1|2|3"))
        assertNull(SessionSummary.decode("a|b|c|d|e|f"))
    }

    @Test
    fun keepsOnlySessionsWhereTheCarGotAPicture() {
        assertEquals(false, SessionSummary.worthKeeping(durationMs = 180_000, aaFrames = 0, mirrorFrames = 0))
        assertEquals(false, SessionSummary.worthKeeping(durationMs = 5_000, aaFrames = 120, mirrorFrames = 120))
        assertEquals(true, SessionSummary.worthKeeping(durationMs = 60_000, aaFrames = 0, mirrorFrames = 900))
        assertEquals(true, SessionSummary.worthKeeping(durationMs = 60_000, aaFrames = 1_800, mirrorFrames = 1_800))
    }
}
