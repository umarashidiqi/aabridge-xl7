package dev.caraalink.car

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Geocoder
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.caraalink.R
import dev.caraalink.connection.CarLink
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings
import dev.caraalink.wireless.HotspotDiscovery
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * What happens once the driver has left the car: a note of where it is parked, and a reminder when
 * the phone's hotspot is still on with no car to serve.
 *
 * "Left" means the link dropped and the car did not come back (the hotspot's reconnect window ran
 * out, or the USB cable came out). Tapping Disconnect does not count: the driver may still be in
 * the seat.
 */
object CarLeft {

    data class Decision(val parking: Boolean, val hotspot: Boolean)

    /** Which notes to post. Pure, so the rules are unit tested. */
    fun decide(
        streamed: Boolean,
        carLeft: Boolean,
        link: CarLink,
        hasFix: Boolean,
        hotspotOn: Boolean,
        parkingEnabled: Boolean,
        hotspotReminderEnabled: Boolean,
    ): Decision {
        if (!streamed || !carLeft) return Decision(parking = false, hotspot = false)
        return Decision(
            parking = parkingEnabled && hasFix,
            hotspot = hotspotReminderEnabled && link == CarLink.HOTSPOT && hotspotOn,
        )
    }

    fun onCarLeft(context: Context, streamed: Boolean, carLeft: Boolean, link: CarLink, spot: Fix?) {
        val app = context.applicationContext
        val d = decide(
            streamed = streamed,
            carLeft = carLeft,
            link = link,
            hasFix = spot != null,
            hotspotOn = link == CarLink.HOTSPOT && hotspotOn(app),
            parkingEnabled = AppSettings.parkingSpotEnabled(app),
            hotspotReminderEnabled = AppSettings.hotspotReminderEnabled(app),
        )
        DiagnosticLogger(app, "car-left").log("streamed=$streamed left=$carLeft link=$link fix=${spot != null} -> $d")
        // The link service is done with this drive, whether the car was left or the driver stopped it.
        if (streamed) TripLog.finish(app, System.currentTimeMillis(), spot?.lat, spot?.lng)
        if (d.parking && spot != null) {
            AppSettings.setLastParking(app, spot.lat, spot.lng, System.currentTimeMillis())
            notifyParking(app, spot)
        }
        if (d.hotspot) notifyHotspot(app)
    }

    /**
     * Android keeps the last hotspot state as a sticky broadcast (13 = enabled). If a ROM does not,
     * an address on a hotspot-style interface says the same.
     */
    fun hotspotOn(context: Context): Boolean {
        val sticky = runCatching {
            context.registerReceiver(null, IntentFilter("android.net.wifi.WIFI_AP_STATE_CHANGED"))
        }.getOrNull()
        if (sticky != null && sticky.hasExtra("wifi_state")) return sticky.getIntExtra("wifi_state", 0) == 13
        return HotspotDiscovery.hotspotAddress() != null
    }

    private fun channel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.car_left_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    private fun notify(context: Context, id: Int, n: android.app.Notification) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        channel(context)
        runCatching { NotificationManagerCompat.from(context).notify(id, n) }
    }

    private fun notifyParking(context: Context, spot: Fix) {
        // The address is a nicety and Geocoder goes to the network, so it runs off the main thread.
        Thread({
            val address = if (Geocoder.isPresent()) runCatching {
                @Suppress("DEPRECATION")
                Geocoder(context, Locale.getDefault()).getFromLocation(spot.lat, spot.lng, 1)
                    ?.firstOrNull()?.let { it.thoroughfare ?: it.featureName ?: it.subLocality }
            }.getOrNull() else null
            val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())
            val text = listOfNotNull(
                context.getString(R.string.parking_at, time),
                address,
                if (spot.accuracyM < 1000f) context.getString(R.string.parking_accuracy, spot.accuracyM.toInt()) else null,
            ).joinToString(" · ")

            val label = Uri.encode(context.getString(R.string.parking_label))
            val map = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${spot.lat},${spot.lng}($label)"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val share = Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.parking_share_text, mapsLink(spot))),
                context.getString(R.string.parking_share),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_car)
                .setContentTitle(context.getString(R.string.parking_title))
                .setContentText(text)
                .setContentIntent(PendingIntent.getActivity(context, 10, map, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .addAction(0, context.getString(R.string.parking_share), PendingIntent.getActivity(context, 11, share, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(false)
                .build()
            notify(context, PARKING_ID, n)
        }, "ParkingNote").start()
    }

    fun mapsLink(spot: Fix) = "https://maps.google.com/?q=${spot.lat},${spot.lng}"

    private fun notifyHotspot(context: Context) {
        // Apps cannot turn the hotspot off themselves, so the note opens the page that can.
        val tether = Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.TetherSettings"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val target = if (tether.resolveActivity(context.packageManager) != null) tether
        else Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_wifi)
            .setContentTitle(context.getString(R.string.hotspot_left_title))
            .setContentText(context.getString(R.string.hotspot_left_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.hotspot_left_text)))
            .setContentIntent(PendingIntent.getActivity(context, 12, target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true)
            .build()
        notify(context, HOTSPOT_ID, n)
    }

    /** The car is back: neither note is true any more. */
    fun clear(context: Context) {
        NotificationManagerCompat.from(context).cancel(PARKING_ID)
        NotificationManagerCompat.from(context).cancel(HOTSPOT_ID)
    }

    private const val CHANNEL_ID = "car_left"
    private const val PARKING_ID = 60
    private const val HOTSPOT_ID = 61
}
