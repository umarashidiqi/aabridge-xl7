package dev.caraalink.settings

import dev.caraalink.LocaleWrap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsNewGateTest {

    @Test
    fun `no what's-new on a fresh install`() {
        assertFalse(AppSettings.shouldShowWhatsNew(lastSeen = 0, current = 25))
    }

    @Test
    fun `what's-new after an update, not on the same version`() {
        assertTrue(AppSettings.shouldShowWhatsNew(lastSeen = 24, current = 25))
        assertFalse(AppSettings.shouldShowWhatsNew(lastSeen = 25, current = 25))
    }

    @Test
    fun `locale mapping`() {
        assertEquals("en", LocaleWrap.localeFor("en")?.language)
        // The JVM may report Indonesian as the legacy "in" or the newer "id"; both are Indonesian.
        assertTrue(LocaleWrap.localeFor("in")?.language in setOf("in", "id"))
        assertNull(LocaleWrap.localeFor("system"))
        assertNull(LocaleWrap.localeFor(null))
    }
}
