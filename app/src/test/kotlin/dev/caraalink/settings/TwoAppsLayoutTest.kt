package dev.caraalink.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** The two-app layout: where it sits in the layout button's cycle, and how far the divider may go. */
class TwoAppsLayoutTest {

    @Test
    fun theLayoutButtonGoesFromTheDashboardToTwoApps() {
        assertEquals(
            listOf(AppSettings.AppsLayout.DASHBOARD, AppSettings.AppsLayout.TWO, AppSettings.AppsLayout.PANEL, AppSettings.AppsLayout.FULL),
            AppSettings.AppsLayout.entries,
        )
        assertEquals(AppSettings.AppsLayout.TWO, AppSettings.appsLayoutOf("two"))
    }

    @Test
    fun neitherPanelGetsNarrowerThanAThird() {
        assertEquals(AppSettings.MIN_TWO_RATIO, AppSettings.twoRatioOf(0.05f))
        assertEquals(AppSettings.MAX_TWO_RATIO, AppSettings.twoRatioOf(0.99f))
        assertEquals(0.5f, AppSettings.twoRatioOf(0.5f))
        assertEquals(AppSettings.DEFAULT_TWO_RATIO, AppSettings.twoRatioOf(Float.NaN))
    }
}
