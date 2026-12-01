package dev.caraalink.service

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.caraalink.MainActivity
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.donation.Donation
import dev.caraalink.ui.isCarConnected
import dev.caraalink.ui.startHotspot

/**
 * Quick Settings tile: a toggle. Off, one tap connects to the XL7 over the hotspot from anywhere; on,
 * tapping again disconnects. A tile tap is a user action, so starting the foreground service from
 * here is allowed. When a donation is due the tile opens the app instead, so the gate is never skipped.
 */
class ConnectTileService : TileService() {

    /** A session is running (connecting, waiting or connected), so the tile should disconnect. */
    private fun linkActive(s: ConnectionSnapshot) =
        s.phase.isCarConnected() || s.link != CarLink.NONE || s.wireless == WirelessPhase.WAITING_HOTSPOT

    override fun onStartListening() {
        qsTile?.apply {
            state = if (linkActive(ConnectionStateHolder.snapshot)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        if (linkActive(ConnectionStateHolder.snapshot)) {
            startService(Intent(this, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_STOP))
            qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
            return
        }
        if (Donation.mustDonate(this, carConnected = false)) {
            val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            @Suppress("DEPRECATION") // startActivityAndCollapse(Intent) is deprecated on 34 but the PendingIntent overload is 34-only
            startActivityAndCollapse(open)
            return
        }
        startHotspot(this)
        qsTile?.apply { state = Tile.STATE_ACTIVE; updateTile() }
    }
}
