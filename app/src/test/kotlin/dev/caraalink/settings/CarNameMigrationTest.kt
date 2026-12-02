package dev.caraalink.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarNameMigrationTest {
    @Test
    fun keepsTheOldNameForSomeoneWhoConnectedBefore() {
        assertEquals("Suzuki XL7", AppSettings.legacyCarName(hasSavedName = false, connectedBefore = true))
    }

    @Test
    fun leavesAChosenNameAlone() {
        assertNull(AppSettings.legacyCarName(hasSavedName = true, connectedBefore = true))
    }

    @Test
    fun aNewInstallGetsTheGenericDefault() {
        assertNull(AppSettings.legacyCarName(hasSavedName = false, connectedBefore = false))
    }
}
