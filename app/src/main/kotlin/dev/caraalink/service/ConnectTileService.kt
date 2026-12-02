package dev.caraalink.service

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.caraalink.MainActivity

/** Quick Settings tile: a connect/disconnect toggle, see [ConnectToggle]. */
class ConnectTileService : TileService() {

    override fun onStartListening() {
        qsTile?.apply {
            state = if (ConnectToggle.linkActive()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        when (ConnectToggle.toggle(this)) {
            ConnectToggle.Result.STOPPED -> qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
            ConnectToggle.Result.STARTED -> qsTile?.apply { state = Tile.STATE_ACTIVE; updateTile() }
            ConnectToggle.Result.OPEN_APP -> {
                val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                @Suppress("DEPRECATION") // startActivityAndCollapse(Intent) is deprecated on 34 but the PendingIntent overload is 34-only
                startActivityAndCollapse(open)
            }
        }
    }
}
