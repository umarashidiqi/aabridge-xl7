package dev.caraalink.ui

import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.wireless.HotspotStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Home v8's hero card: the chip, title, words and button for each state. */
class HomeCopyTest {

    private fun copy(state: HomeState, status: HotspotStatus = HotspotStatus.IDLE, mode: AppSettings.CarMode = AppSettings.CarMode.AA, phoneScreen: Boolean = false) =
        homeCopy(state, status, mode, phoneScreen)

    @Test
    fun theStepsCountOneToThreeOnTheWayToTheCar() {
        assertEquals(1, copy(HomeState.NEEDS_TAP).step)
        assertEquals(2, copy(HomeState.READY).step)
        assertEquals(3, copy(HomeState.WAITING_HOTSPOT).step)
        assertNull(copy(HomeState.NOT_FOUND).step)
        assertNull(copy(HomeState.CONNECTED).step)
    }

    @Test
    fun onlyAConnectedCarSaysConnected() {
        for (state in HomeState.entries) {
            for (status in HotspotStatus.entries) {
                val c = copy(state, status)
                if (state == HomeState.CONNECTED) {
                    assertEquals(R.string.ring_connected, c.chip)
                    assertEquals(ChipTone.LIVE, c.chipTone)
                } else {
                    assertNotEquals(R.string.ring_connected, c.chip)
                    assertNotEquals(ChipTone.LIVE, c.chipTone)
                }
            }
        }
    }

    @Test
    fun eachStateHasItsOwnButton() {
        assertEquals(HomeCta.OPEN_AA, copy(HomeState.NEEDS_TAP).cta)
        assertEquals(HomeCta.CONNECT, copy(HomeState.READY).cta)
        assertEquals(HomeCta.CONNECT, copy(HomeState.NOT_FOUND).cta)
        assertEquals(HomeCta.DISCONNECT, copy(HomeState.WAITING_HOTSPOT).cta)
        assertEquals(HomeCta.DISCONNECT, copy(HomeState.CONNECTED).cta)
    }

    @Test
    fun readyAsksForTheHotspotAndNamesTheCar() {
        val c = copy(HomeState.READY)
        assertEquals(R.string.home_hotspot_title, c.title)
        assertEquals(R.string.home_ready_body_v8, c.body)
        assertEquals(true, c.bodyNamesCar)
        assertEquals(ChipTone.NEUTRAL, c.chipTone)
    }

    @Test
    fun busyPortsAreSaidAsSuch() {
        assertEquals(R.string.home_ports_busy_title, copy(HomeState.NOT_FOUND, HotspotStatus.PORTS_BUSY).title)
        assertEquals(R.string.home_not_found_title, copy(HomeState.NOT_FOUND, HotspotStatus.NOT_FOUND).title)
        assertEquals(ChipTone.ALERT, copy(HomeState.NOT_FOUND).chipTone)
    }

    @Test
    fun waitingSaysWhatTheHotspotSearchFound() {
        val bodies = mapOf(
            HotspotStatus.IDLE to R.string.home_hotspot_searching,
            HotspotStatus.SEARCHING to R.string.home_hotspot_searching,
            HotspotStatus.GREETED to R.string.home_hotspot_greeted,
            HotspotStatus.SILENT to R.string.home_hotspot_silent,
            HotspotStatus.NOT_FOUND to R.string.home_hotspot_not_found,
            HotspotStatus.PORTS_BUSY to R.string.home_ports_busy_body,
            HotspotStatus.HOTSPOT_OFF to R.string.home_hotspot_off,
        )
        assertEquals(HotspotStatus.entries.toSet(), bodies.keys)
        bodies.forEach { (status, body) ->
            val c = copy(HomeState.WAITING_HOTSPOT, status)
            assertEquals(status.name, body, c.body)
            assertEquals(R.string.home_hotspot_waiting_title, c.title)
            assertEquals(ChipTone.SEARCH, c.chipTone)
        }
    }

    @Test
    fun connectedSaysWhatTheCarShows() {
        assertEquals(R.string.home_connected_on, copy(HomeState.CONNECTED).body)
        assertEquals(R.string.home_apps_on, copy(HomeState.CONNECTED, mode = AppSettings.CarMode.APPS).body)
        assertEquals(R.string.phone_screen_waiting_body, copy(HomeState.CONNECTED, mode = AppSettings.CarMode.PHONE).body)
        assertEquals(R.string.home_phone_on, copy(HomeState.CONNECTED, mode = AppSettings.CarMode.PHONE, phoneScreen = true).body)
    }

    @Test
    fun theNeedsTapStateIsOrange() {
        val c = copy(HomeState.NEEDS_TAP)
        assertEquals(ChipTone.ALERT, c.chipTone)
        assertEquals(R.string.home_needs_tap_body, c.body)
    }
}
