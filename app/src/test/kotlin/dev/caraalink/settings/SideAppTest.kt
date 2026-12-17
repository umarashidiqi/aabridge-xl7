package dev.caraalink.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SideAppTest {
    private val offered = listOf("com.google.android.youtube", "com.android.chrome", "com.google.android.apps.maps")
    private val maps = "com.google.android.apps.maps"

    @Test fun theDriversPickWinsWhileItIsOffered() =
        assertEquals("com.android.chrome", AppSettings.sideAppOf("com.android.chrome", offered, maps))

    @Test fun navigationUntilTheDriverPicks() =
        assertEquals(maps, AppSettings.sideAppOf(null, offered, maps))

    @Test fun aPickTakenOffTheListFallsBackToNavigation() =
        assertEquals(maps, AppSettings.sideAppOf("com.instagram.android", offered, maps))

    @Test fun noPickAndNoNavigationAppMeansNoSmallPanelApp() =
        assertNull(AppSettings.sideAppOf(null, offered, null))
}
