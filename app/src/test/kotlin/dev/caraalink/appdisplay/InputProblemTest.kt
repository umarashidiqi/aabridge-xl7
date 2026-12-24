package dev.caraalink.appdisplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationTargetException

class InputProblemTest {
    private val xiaomi = "Injecting input events requires the caller (or the source of the instrumentation, if any) " +
        "to have the INJECT_EVENTS permission."

    @Test
    fun touchesThatGoThroughAreNoProblem() = assertEquals("", AppDisplayService.inputProblemOf(null, true))

    @Test
    fun aRefusedTouchCountsEvenWhenThePermissionLooksGranted() =
        assertEquals(xiaomi, AppDisplayService.inputProblemOf(xiaomi, true))

    @Test
    fun aMissingPermissionCountsBeforeAnyTouch() =
        assertTrue(AppDisplayService.inputProblemOf(null, false).contains("INJECT_EVENTS"))

    @Test
    fun theRefusalIsFoundBehindReflection() =
        assertEquals(xiaomi, AppDisplayService.deniedBy(InvocationTargetException(SecurityException(xiaomi))))

    @Test
    fun otherFailuresAreNotARefusal() {
        assertNull(AppDisplayService.deniedBy(InvocationTargetException(IllegalStateException("x"))))
        assertNull(AppDisplayService.deniedBy(NoSuchMethodException("injectInputEvent")))
    }
}
