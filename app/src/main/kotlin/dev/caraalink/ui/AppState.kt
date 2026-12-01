package dev.caraalink.ui

import dev.caraalink.connection.WirelessPhase
import dev.caraalink.connection.ConnectionPhase

enum class HomeState { READY, NEEDS_TAP, CONNECTED, NOT_FOUND, WAITING_HOTSPOT }

/** The server comes first: without it Android Auto cannot run. The phone screen mode needs none. */
fun homeState(
    serverRunning: Boolean,
    carConnected: Boolean,
    wireless: WirelessPhase = WirelessPhase.IDLE,
    phoneMode: Boolean = false,
): HomeState = when {
    !serverRunning && !phoneMode -> HomeState.NEEDS_TAP
    carConnected -> HomeState.CONNECTED
    wireless == WirelessPhase.WAITING_HOTSPOT -> HomeState.WAITING_HOTSPOT
    wireless == WirelessPhase.NOT_FOUND -> HomeState.NOT_FOUND
    else -> HomeState.READY
}

fun ConnectionPhase.isCarConnected(): Boolean =
    this == ConnectionPhase.ATTACHED || this == ConnectionPhase.STREAMING || this == ConnectionPhase.RECONNECTING

data class SetupProgress(
    val permissionsGranted: Boolean,
    val devModeConfirmed: Boolean,
    val serverRunning: Boolean,
    val carConnectedOnce: Boolean,
    /** False with Gearslip as the Android Auto source: Google's app, its developer mode and server are not needed. */
    val googleAa: Boolean = true,
)

/** First unfinished step, 1..4, or 5 when all are done. A running server proves developer mode is on. */
fun SetupProgress.currentStep(): Int = when {
    !permissionsGranted -> 1
    googleAa && !(devModeConfirmed || serverRunning) -> 2
    googleAa && !serverRunning -> 3
    !carConnectedOnce -> 4
    else -> 5
}
