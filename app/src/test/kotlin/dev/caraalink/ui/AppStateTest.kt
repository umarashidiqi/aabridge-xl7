package dev.caraalink.ui

import dev.caraalink.connection.WirelessPhase
import org.junit.Assert.assertEquals
import org.junit.Test

class AppStateTest {

    @Test
    fun homeStates() {
        assertEquals(HomeState.NEEDS_TAP, homeState(serverRunning = false, carConnected = false))
        assertEquals(HomeState.NEEDS_TAP, homeState(serverRunning = false, carConnected = true))
        assertEquals(HomeState.READY, homeState(serverRunning = true, carConnected = false))
        assertEquals(HomeState.CONNECTED, homeState(serverRunning = true, carConnected = true))
    }

    @Test
    fun setupSteps() {
        assertEquals(1, SetupProgress(false, false, false, false).currentStep())
        assertEquals(2, SetupProgress(true, false, false, false).currentStep())
        assertEquals(3, SetupProgress(true, true, false, false).currentStep())
        assertEquals(4, SetupProgress(true, false, true, false).currentStep())
        assertEquals(5, SetupProgress(true, false, true, true).currentStep())
        // Gearslip needs neither Android Auto's developer mode nor its server.
        assertEquals(4, SetupProgress(true, false, false, false, googleAa = false).currentStep())
        assertEquals(1, SetupProgress(false, false, false, false, googleAa = false).currentStep())
    }

    @Test
    fun hotspotHomeStates() {
        assertEquals(HomeState.WAITING_HOTSPOT, homeState(true, false, WirelessPhase.WAITING_HOTSPOT))
        // The server still comes first: nothing works without Android Auto listening.
        assertEquals(HomeState.NEEDS_TAP, homeState(false, false, WirelessPhase.WAITING_HOTSPOT))
        assertEquals(HomeState.CONNECTED, homeState(true, true, WirelessPhase.WAITING_HOTSPOT))
        assertEquals(HomeState.NOT_FOUND, homeState(true, false, WirelessPhase.NOT_FOUND))
        assertEquals(HomeState.CONNECTED, homeState(true, true, WirelessPhase.IDLE))
    }

    @Test
    fun phoneScreenModeNeedsNoServer() {
        assertEquals(HomeState.CONNECTED, homeState(false, true, phoneMode = true))
        assertEquals(HomeState.READY, homeState(false, false, phoneMode = true))
        assertEquals(HomeState.WAITING_HOTSPOT, homeState(false, false, WirelessPhase.WAITING_HOTSPOT, phoneMode = true))
    }
}
