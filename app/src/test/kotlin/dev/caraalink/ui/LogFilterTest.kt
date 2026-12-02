package dev.caraalink.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogFilterTest {
    private val aa = "2026-12-02T10:11:12.345  [aa-session] RX MEDIA_START on video session=1"
    private val car = "2026-12-02T10:11:12.400  [car-session] Head unit: Carbit-36d1"
    private val failed = "2026-12-02T10:11:13.000  [wireless] hello failed: timeout"

    @Test
    fun allShowsEverything() {
        listOf(aa, car, failed).forEach { assertTrue(LogFilter.ALL.matches(it)) }
    }

    @Test
    fun problemsShowsOnlyFailures() {
        assertTrue(LogFilter.PROBLEMS.matches(failed))
        assertFalse(LogFilter.PROBLEMS.matches(aa))
    }

    @Test
    fun splitsAndroidAutoFromTheCarLink() {
        assertTrue(LogFilter.ANDROID_AUTO.matches(aa))
        assertFalse(LogFilter.ANDROID_AUTO.matches(car))
        assertTrue(LogFilter.CAR.matches(car))
        assertTrue(LogFilter.CAR.matches(failed))
        assertFalse(LogFilter.CAR.matches(aa))
    }

    @Test
    fun problemsSkipsArtChatter() {
        val art = "2026-12-02T10:49:18.318  [app] 12-02 10:49:18.316 W n.aabridge.test: Method void x() failed lock verification and will run slower."
        assertFalse(LogFilter.PROBLEMS.matches(art))
    }
}
