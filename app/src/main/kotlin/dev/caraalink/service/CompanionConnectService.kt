package dev.caraalink.service

import android.annotation.SuppressLint
import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.isCarConnected
import dev.caraalink.ui.startHotspot

/**
 * Auto-connect: the system calls this when the car we associated through CompanionDeviceManager comes
 * into range (its Bluetooth connects). A CDM association grants the exemption to start the foreground
 * session from the background, which a plain Bluetooth receiver does not get on Android 12+.
 */
@RequiresApi(Build.VERSION_CODES.S)
class CompanionConnectService : CompanionDeviceService() {

    @SuppressLint("MissingPermission")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        if (!AppSettings.autoConnect(this)) return
        if (ConnectionStateHolder.snapshot.phase.isCarConnected()) return
        Log.i(TAG, "car appeared (${associationInfo.displayName}); starting the session")
        startHotspot(this)
    }

    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        // The session ends on its own when the link drops; nothing to do here.
    }

    private companion object {
        const val TAG = "CompanionConnect"
    }
}
