package dev.caraalink.service

import android.content.Context
import android.content.Intent
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.donation.Donation
import dev.caraalink.ui.isCarConnected
import dev.caraalink.ui.startHotspot

/**
 * One tap from outside the app (Quick Settings tile, home screen widget): connect over the hotspot,
 * or disconnect when a session is already running. The tap is a user action, so starting the
 * foreground service from it is allowed. When a donation is due the caller opens the app instead,
 * so the gate is never skipped.
 */
object ConnectToggle {

    enum class Result { STOPPED, STARTED, OPEN_APP }

    /** A session is running (connecting, waiting or connected), so a tap should disconnect. */
    fun linkActive(s: ConnectionSnapshot = ConnectionStateHolder.snapshot) =
        s.phase.isCarConnected() || s.link != CarLink.NONE || s.wireless == WirelessPhase.WAITING_HOTSPOT

    /** True when a tap must open the app (donation due) instead of connecting. */
    fun needsApp(context: Context) = !linkActive() && Donation.mustDonate(context, carConnected = false)

    fun toggle(context: Context): Result {
        if (linkActive()) {
            context.startService(Intent(context, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_STOP))
            return Result.STOPPED
        }
        if (needsApp(context)) return Result.OPEN_APP
        startHotspot(context)
        return Result.STARTED
    }
}
