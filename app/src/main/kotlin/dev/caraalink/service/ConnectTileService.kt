package dev.caraalink.service

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.caraalink.MainActivity
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.donation.Donation
import dev.caraalink.ui.isCarConnected
import dev.caraalink.ui.startHotspot

/**
 * Quick Settings tile: one tap connects to the XL7 over the hotspot, from anywhere. A tile tap is a
 * user action, so starting the foreground service from here is allowed. When a donation is due the
 * tile opens the app instead, so the gate is never skipped.
 */
class ConnectTileService : TileService() {

    override fun onStartListening() {
        qsTile?.apply {
            state = if (ConnectionStateHolder.snapshot.phase.isCarConnected()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        if (Donation.mustDonate(this, ConnectionStateHolder.snapshot.phase.isCarConnected())) {
            val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            @Suppress("DEPRECATION") // startActivityAndCollapse(Intent) is deprecated on 34 but the PendingIntent overload is 34-only
            startActivityAndCollapse(open)
            return
        }
        startHotspot(this)
    }
}
