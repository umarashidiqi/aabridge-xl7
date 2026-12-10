package dev.caraalink.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which phones get the Autostart note: Xiaomi and its Redmi and POCO brands, however they report it. */
class BackgroundGuardTest {

    @Test
    fun xiaomiRedmiAndPocoHaveTheAutostartPage() {
        assertTrue(BackgroundGuard.isXiaomi("Xiaomi", "Redmi"))
        assertTrue(BackgroundGuard.isXiaomi("Xiaomi", "POCO"))
        assertTrue(BackgroundGuard.isXiaomi(null, "Redmi"))
    }

    @Test
    fun otherPhonesDoNot() {
        assertFalse(BackgroundGuard.isXiaomi("samsung", "samsung"))
        assertFalse(BackgroundGuard.isXiaomi(null, null))
    }
}
