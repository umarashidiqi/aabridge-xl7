package dev.caraalink.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.caraalink.MainActivity
import dev.caraalink.R
import dev.caraalink.settings.AppSettings

/**
 * The Android Auto "head unit server" stops when the phone reboots, and the car then shows "Android
 * Auto needs a tap". After a reboot this posts one reminder to reopen AA Bridge and start it again.
 * Only a notification, no foreground service, so it is allowed from this background broadcast.
 */
class BootReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        // The car apps' service ended with the restart: it starts itself again once the phone is on Wi-Fi.
        dev.caraalink.appdisplay.AutoStartJob.schedule(context)
        if (!AppSettings.setupComplete(context)) return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return

        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(context.getString(R.string.reminder_server_title))
            .setContentText(context.getString(R.string.reminder_server_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.reminder_server_text)))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n)
    }

    private companion object {
        const val CHANNEL_ID = "reminders"
        const val NOTIFICATION_ID = 42
    }
}
