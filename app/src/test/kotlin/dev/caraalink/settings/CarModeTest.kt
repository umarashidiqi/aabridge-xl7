package dev.caraalink.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class CarModeTest {

    @Test
    fun everySavedModeReadsBackAndAnUnknownOneIsAndroidAuto() {
        AppSettings.CarMode.entries.forEach { assertEquals(it, AppSettings.carModeOf(it.key)) }
        // What older versions saved.
        assertEquals(AppSettings.CarMode.AA, AppSettings.carModeOf("aa"))
        assertEquals(AppSettings.CarMode.PHONE, AppSettings.carModeOf("phone"))
        assertEquals(AppSettings.CarMode.AA, AppSettings.carModeOf(null))
        assertEquals(AppSettings.CarMode.AA, AppSettings.carModeOf("something-new"))
    }

    @Test
    fun theLayoutDefaultsToTheDashboard() {
        AppSettings.AppsLayout.entries.forEach { assertEquals(it, AppSettings.appsLayoutOf(it.key)) }
        assertEquals(AppSettings.AppsLayout.DASHBOARD, AppSettings.appsLayoutOf(null))
    }

    @Test
    fun theHomePickerFollowsTheModeOrder() {
        // ui/HomeScreen.kt picks by ordinal: AA, phone screen, apps.
        assertEquals(listOf("aa", "phone", "apps"), AppSettings.CarMode.entries.map { it.key })
    }
}
